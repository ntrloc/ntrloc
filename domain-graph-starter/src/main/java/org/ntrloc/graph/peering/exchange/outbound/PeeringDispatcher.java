/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.OutboundHandshake;
import org.ntrloc.graph.peering.exchange.PeeringClient;
import org.ntrloc.graph.peering.exchange.PeeringProblems;
import org.ntrloc.graph.peering.exchange.RequestSigning;
import org.ntrloc.graph.configuration.peering.OutboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import java.io.IOException;
import java.security.PrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.OutboundStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.ntrloc.graph.runtime.problem.ProblemsChanged;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Delivers the outbox over each accepted relationship, asynchronously, on a poll and whenever nudged. Changes go in
 * batches, one at a time per relationship across the cluster; files' bytes go on their own, and only what needs a file
 * waits for it. Each transfer runs on its own virtual thread.
 */
public class PeeringDispatcher implements DisposableBean {

    private static final Logger LOG = LoggerFactory.getLogger(PeeringDispatcher.class);
    private static final int BATCH = 100;
    /** A refused message waits 1s, doubling with each refusal, up to this, before it goes again. */
    private static final Duration MAX_RETRY_WAIT = Duration.ofMinutes(5);
    private static final long SLOW_MS = 5_000;
    /** How far into the queue to look for what can go, past what's held. */
    private static final int SCAN = 1000;

    private final PeeringRelationshipService relationships;
    private final PeeringOutboxStore outbox;
    private final PeeringContentOutboxStore content;
    private final PeeringClient client;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<OutboundHandshake> outboundHandshake;
    private final ObjectProvider<PeeringTypeLending> lending;
    private final Map<UUID, PrivateKey> keys = new ConcurrentHashMap<>();
    private final Clock clock;
    private final ReentrantLock running = new ReentrantLock();
    private final AtomicBoolean nudged = new AtomicBoolean();
    private final ExecutorService background = Executors.newSingleThreadExecutor(Thread.ofVirtual().name("peering-dispatch").factory());
    /** Each transfer on a thread of its own. */
    private final ExecutorService transferring = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("peering-transfer-", 0).factory());
    private final Transfers transfers;
    /** Relationships with a delivery of changes under way on this node: one at a time each. */
    private final java.util.Set<UUID> delivering = ConcurrentHashMap.newKeySet();
    /** Where the next pass starts offering slots, so peers take turns. */
    private int turn;
    private final DeliveryScope scope;
    private final OutboundStateStore peers;
    private final Duration unreachableAfter;
    private final ObjectProvider<ProblemsChanged> problemsChanged;
    /** When the last pass began: a peer unreachable for long enough since then has just become a problem. */
    private volatile Instant lastPass = Instant.EPOCH;

    /**
     * Creates the dispatcher.
     *
     * @param relationships the relationships
     * @param outbox the messages waiting
     * @param content the files waiting
     * @param client sends them
     * @param transactions marks what's sent
     * @param objectMapper writes the messages
     * @param outboundHandshake checks relationships with their targets
     * @param lending what each relationship lends
     * @param peers the peers that can't be sent to
     * @param unreachableAfter how long a peer can't be reached before that's a problem
     * @param problemsChanged tells admins problems changed
     * @param transfers how many transfers may go at once
     */
    public PeeringDispatcher(PeeringRelationshipService relationships, PeeringOutboxStore outbox, PeeringContentOutboxStore content, PeeringClient client, TransactionTemplate transactions,
                      ObjectMapper objectMapper, ObjectProvider<OutboundHandshake> outboundHandshake,
                      ObjectProvider<PeeringTypeLending> lending, OutboundStateStore peers, Duration unreachableAfter,
                      ObjectProvider<ProblemsChanged> problemsChanged, Transfers transfers) {
        this(relationships, outbox, content, client, transactions, objectMapper, outboundHandshake, lending, peers, unreachableAfter,
                problemsChanged, transfers, Clock.systemUTC());
    }

    /**
     * clock: what "now" is, for when to send again; a test fixes it.
     *
     * @param relationships the relationships
     * @param outbox the messages waiting
     * @param content the files waiting
     * @param client sends them
     * @param transactions marks what's sent
     * @param objectMapper writes the messages
     * @param outboundHandshake checks relationships with their targets
     * @param lending what each relationship lends
     * @param peers the peers that can't be sent to
     * @param unreachableAfter how long a peer can't be reached before that's a problem
     * @param problemsChanged tells admins problems changed
     * @param transfers how many transfers may go at once
     * @param clock what "now" is
     */
    public PeeringDispatcher(PeeringRelationshipService relationships, PeeringOutboxStore outbox, PeeringContentOutboxStore content, PeeringClient client, TransactionTemplate transactions,
                      ObjectMapper objectMapper, ObjectProvider<OutboundHandshake> outboundHandshake,
                      ObjectProvider<PeeringTypeLending> lending, OutboundStateStore peers, Duration unreachableAfter,
                      ObjectProvider<ProblemsChanged> problemsChanged, Transfers transfers, Clock clock) {
        this.clock = clock;
        this.transfers = transfers;
        this.peers = peers;
        this.unreachableAfter = unreachableAfter;
        this.problemsChanged = problemsChanged;
        this.lending = lending;
        this.relationships = relationships;
        this.outbox = outbox;
        this.content = content;
        this.client = client;
        this.transactions = transactions;
        this.objectMapper = objectMapper;
        this.outboundHandshake = outboundHandshake;
        this.scope = new DeliveryScope(objectMapper);
    }

    /** Deliver soon, without waiting for the next poll. Nudges arriving while one is pending are folded into it. */
    public void nudge() {
        if (nudged.compareAndSet(false, true)) {
            background.execute(() -> {
                nudged.set(false);
                dispatchAll();
            });
        }
    }

    @Scheduled(fixedDelayString = "${ntrloc.peering.poll-interval:5000}")
    void poll() {
        dispatchAll();
    }

    /**
     * A pass: free slots offered to peers in turn, one transfer each per round, until none can start anything more. A
     * transfer that ends nudges another pass, so what it freed (or made ready) is taken up.
     */
    void dispatchAll() {
        if (!running.tryLock()) {
            nudge(); // one pass at a time on this node; go again once it's done
            return;
        }
        try {
            Instant pass = clock.instant();
            List<OutboundRelationshipRecord> accepted = new ArrayList<>(relationships.outbound(OutboundStatus.ACCEPTED));
            if (accepted.isEmpty()) return;
            java.util.Collections.rotate(accepted, -(turn++ % accepted.size()));
            Map<UUID, java.util.Optional<OutboundStateStore.PeerState>> blocked = new java.util.HashMap<>();
            for (OutboundRelationshipRecord r : accepted) {
                var state = peers.of(r.relationshipId());
                blocked.put(r.relationshipId(), state);
                // A peer unreachable for long enough since the last pass has just become a problem.
                state.filter(b -> b.state() == OutboundStateStore.State.UNREACHABLE).map(b -> b.since().plus(unreachableAfter))
                        .filter(due -> due.isAfter(lastPass) && !due.isAfter(pass)).ifPresent(_ -> problemsChanged());
            }
            // A relationship's changes are offered a slot once a pass (a delivery takes all that's ready); its files, as
            // long as there are slots and files that can go.
            java.util.Set<UUID> offered = new java.util.HashSet<>();
            boolean started;
            do {
                started = false;
                for (OutboundRelationshipRecord r : accepted) {
                    try {
                        if (offered.add(r.relationshipId())) started |= startChanges(r, pass);
                        started |= startFile(r, blocked.get(r.relationshipId()).isPresent());
                    } catch (RuntimeException e) {
                        // One relationship failing unexpectedly mustn't hold up the others.
                        LOG.error("Couldn't start delivering over {} to {}", r.relationshipId(), r.targetName(), e);
                    }
                }
            } while (started);
            lastPass = pass;
        } finally {
            running.unlock();
        }
    }

    /** A delivery of a peer's ready changes, if none is under way for it and there's a slot. */
    private boolean startChanges(OutboundRelationshipRecord relationship, Instant pass) {
        UUID id = relationship.relationshipId();
        if (delivering.contains(id) || !transfers.take(id)) return false;
        delivering.add(id);
        transferring.execute(() -> {
            long started = System.nanoTime();
            boolean sent = false;
            try {
                sent = dispatchOver(relationship, pass);
            } catch (RuntimeException e) {
                LOG.error("Couldn't deliver over {} to {}", id, relationship.targetName(), e);
            } finally {
                delivering.remove(id);
                // A peer turned away for want of a slot is offered it again at once, but only after a delivery that
                // sent something: one that found nothing ready leaves it to the next poll, so passes can't chase each other.
                if (transfers.release(id, false) && sent) nudge();
                long took = (System.nanoTime() - started) / 1_000_000;
                if (took > SLOW_MS) LOG.warn("Delivering changes to {} over {} took {} ms", relationship.targetName(), id, took);
            }
        });
        return true;
    }

    /**
     * A file's bytes to a peer, if one can go and there's a slot for it: not to a peer nothing can be sent to now (its
     * probe says when it's back), and a large one only while a slot's left for small files and changes.
     */
    private boolean startFile(OutboundRelationshipRecord relationship, boolean blocked) {
        UUID id = relationship.relationshipId();
        if (blocked || !transfers.take(id)) return false;
        boolean mayLarge = transfers.mayTakeLarge(id);
        var unit = content.claim(id, !mayLarge, transfers.smallBelow());
        if (unit.isEmpty()) {
            transfers.release(id, false);
            return false;
        }
        boolean large = unit.get().length() >= transfers.smallBelow();
        if (large) transfers.large(id);
        transferring.execute(() -> {
            try {
                sendFile(relationship, unit.get());
            } catch (RuntimeException e) {
                LOG.error("Couldn't send binary {} to {}", unit.get().binaryId(), relationship.targetName(), e);
                content.refused(unit.get().id(), Delivery.Reason.FAILED, "Unexpected: " + e.getMessage(), clock.instant().plus(MAX_RETRY_WAIT));
            } finally {
                transfers.release(id, large);
                nudge();
            }
        });
        return true;
    }

    /** True if it sent something. */
    private boolean dispatchOver(OutboundRelationshipRecord relationship, Instant pass) {
        // A peer nothing can be sent to gets only a probe, when it's due; answered, delivery resumes.
        var blocked = peers.of(relationship.relationshipId());
        blocked.filter(b -> b.state() == OutboundStateStore.State.UNREACHABLE).map(b -> b.since().plus(unreachableAfter))
                .filter(due -> due.isAfter(lastPass) && !due.isAfter(pass)).ifPresent(_ -> problemsChanged());
        if (blocked.isPresent() && (clock.instant().isBefore(blocked.get().nextProbeAt()) || !probe(relationship))) return false;
        Result result;
        boolean sent = false;
        do {
            result = dispatch(relationship); // full batches: keep going until the target is caught up or fails
            sent |= result == Result.MORE || result == Result.SENT;
        } while (result == Result.MORE);
        // Cleared only once something got through, or nothing was left to send: a probe answered while sending still
        // fails keeps the peer's state, and how long it's lasted.
        if (blocked.isPresent() && (result == Result.IDLE || result == Result.SENT) && peers.clear(relationship.relationshipId())) {
            LOG.info("{} can be sent to again", relationship.targetName());
            problemsChanged();
        }
        return sent;
    }

    /** One request's worth over one relationship: MORE when a full batch went, so there may be more. */
    private Result dispatch(OutboundRelationshipRecord relationship) {
        UUID id = relationship.relationshipId();
        Result result = transactions.execute(_ -> {
            if (!outbox.tryLockRelationship(id)) return Result.IDLE; // another node is delivering over it
            List<DeliveryScope.Chosen> chosen = scope.choose(outbox.lockPending(id, SCAN), clock.instant(), BATCH, content.unsent(id));
            if (chosen.isEmpty()) return Result.IDLE;
            List<PeeringOutboxStore.Pending> pending = numbered(id, chosen.stream().map(DeliveryScope.Chosen::message).toList());
            var ids = pending.stream().map(PeeringOutboxStore.Pending::id).toList();
            Attempt attempt = send(relationship, pending, chosen);
            if (attempt.failure() == null) {
                recordOutcome(relationship, pending, attempt.outcome());
                return pending.size() == BATCH ? Result.MORE : Result.SENT;
            }
            failed(relationship, ids, attempt.failure());
            return attempt.failure().kind() == PeerFailure.Kind.ENDED ? Result.ENDED : Result.FAILED;
        });
        if (result == Result.ENDED) {
            background.execute(() -> outboundHandshake.getObject().check(id));
        }
        return result == null ? Result.IDLE : result;
    }

    /** IDLE: nothing was ready; SENT: a batch went; MORE: a full one went, so there may be more. */
    private enum Result { IDLE, SENT, MORE, FAILED, ENDED }

    /**
     * A probe of a peer nothing could be sent to: its status, signed. Answered, true (delivery is tried); not, its
     * state is recorded again, with the next probe's time. A relationship that has ended is left to its check.
     */
    private boolean probe(OutboundRelationshipRecord relationship) {
        UUID id = relationship.relationshipId();
        PeerFailure failure;
        try {
            PeeringClient.Response response = client.post(relationship.targetUrl(), "/peering/v1/status", id.toString(), key(relationship),
                    OutboundHandshake.targetKey(relationship), "");
            if (response.ok()) return true;
            failure = PeerFailure.of(response, objectMapper);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            failure = PeerFailure.of(e);
        }
        if (failure.kind() == PeerFailure.Kind.ENDED) {
            background.execute(() -> outboundHandshake.getObject().check(id));
            return false;
        }
        recordFailure(id, failure);
        return false;
    }

    /**
     * Records why the peer can't be sent to. A new state that's a problem at once (not unreachable: that waits, so a
     * blip raises nothing) changes the Operations screen.
     */
    private OutboundStateStore.PeerState recordFailure(UUID relationshipId, PeerFailure failure) {
        var current = peers.of(relationshipId);
        var before = current.map(OutboundStateStore.PeerState::state).orElse(null);
        var after = failure.after(relationshipId, current, clock.instant());
        peers.save(after);
        if (after.state() != before && (after.state() != OutboundStateStore.State.UNREACHABLE || before != null)) problemsChanged();
        return after;
    }

    /** What's held changed outside a delivery (an admin's Try again): open screens should look again. */
    public void problemsChangedNow() {
        problemsChanged();
    }

    private void problemsChanged() {
        var changed = problemsChanged.getIfAvailable();
        if (changed != null) changed.publish();
    }

    /** How sending went: failure null if the target answered for each message (outcome); else why it couldn't. */
    private record Attempt(@org.springframework.lang.Nullable PeerFailure failure, @org.springframework.lang.Nullable Delivery.Outcome outcome) {
    }

    private Attempt send(OutboundRelationshipRecord relationship, List<PeeringOutboxStore.Pending> pending, List<DeliveryScope.Chosen> chosen) {
        UUID id = relationship.relationshipId();
        try {
            List<Delivery.Message> messages = withAfter(messages(pending), pending, chosen);
            PeeringClient.Response response = client.post(relationship.targetUrl(), "/peering/v1/deliveries", id.toString(), key(relationship),
                    OutboundHandshake.targetKey(relationship), objectMapper.writeValueAsString(new Delivery.Batch(messages)));
            if (response.ok()) return new Attempt(null, objectMapper.readValue(response.body(), Delivery.Outcome.class));
            return new Attempt(PeerFailure.of(response, objectMapper), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Attempt(PeerFailure.unreachable(PeerFailure.Observed.OTHER, "interrupted"), null);
        } catch (Exception e) {
            return new Attempt(PeerFailure.of(e), null);
        }
    }

    /** Each message with the earlier ones of its batch it depends on, by their delivery sequence. */
    private static List<Delivery.Message> withAfter(List<Delivery.Message> messages, List<PeeringOutboxStore.Pending> pending, List<DeliveryScope.Chosen> chosen) {
        Map<UUID, Long> sequences = new java.util.HashMap<>();
        for (PeeringOutboxStore.Pending p : pending) sequences.put(p.id(), p.deliverySequence());
        List<Delivery.Message> result = new ArrayList<>(messages.size());
        for (int i = 0; i < messages.size(); i++) {
            result.add(messages.get(i).after(chosen.get(i).after().stream().map(sequences::get).toList()));
        }
        return result;
    }

    /**
     * What the target applied is delivered. What it refused waits (1s, doubling with each refusal, up to five minutes)
     * and goes again, holding up only what depends on it; what waited for it in the batch (WAITING) goes with it. A
     * message it didn't answer for at all is left as it was.
     */
    void recordOutcome(OutboundRelationshipRecord relationship, List<PeeringOutboxStore.Pending> pending, Delivery.Outcome outcome) {
        Map<Long, PeeringOutboxStore.Pending> bySequence = new java.util.HashMap<>();
        for (PeeringOutboxStore.Pending p : pending) bySequence.put(p.deliverySequence(), p);
        var applied = outcome.applied().stream().map(bySequence::get).filter(java.util.Objects::nonNull).toList();
        var delivered = applied.stream().map(PeeringOutboxStore.Pending::id).toList();
        if (!delivered.isEmpty()) outbox.markDelivered(delivered);
        // A refused message that went may clear a problem; one refused definitely, or FAILED often, may make one.
        boolean changesProblems = applied.stream().anyMatch(p -> p.refusal() != null);
        int refused = 0;
        for (Delivery.Refused r : outcome.refused()) {
            PeeringOutboxStore.Pending p = bySequence.get(r.sequence());
            if (p != null && r.reason() != Delivery.Reason.WAITING) {
                refused++;
                changesProblems |= refused(relationship, p, r);
            }
        }
        if (changesProblems) problemsChanged();
        LOG.info("Delivered {} message(s) to {} over {}{}", delivered.size(), relationship.targetName(), relationship.relationshipId(),
                refused == 0 ? "" : ", " + refused + " refused");
    }

    /** Records a refusal, and says whether it may change the problems shown. */
    private boolean refused(OutboundRelationshipRecord relationship, PeeringOutboxStore.Pending p, Delivery.Refused r) {
        if (r.reason().definite()) {
            // Asking again gets the same answer until something changes: held until an admin tries again.
            outbox.markRefused(p.id(), r.reason(), r.text(), null);
            LOG.warn("{} refused {} {} ({}): {}; held until it's tried again", relationship.targetName(), p.kind(), r.sequence(), r.reason(), r.text());
            return p.refusal() != r.reason();
        }
        Duration wait = retryWait(p.refusals());
        outbox.markRefused(p.id(), r.reason(), r.text(), clock.instant().plus(wait));
        LOG.warn("{} refused {} {} ({}): {}; sending it again in {}s", relationship.targetName(), p.kind(), r.sequence(), r.reason(), r.text(),
                wait.toSeconds());
        return p.refusals() + 1 >= PeeringProblems.PERSISTS_AFTER_ATTEMPTS;
    }

    private static Duration retryWait(int refusals) {
        Duration wait = Duration.ofSeconds(1L << Math.min(refusals, 20));
        return wait.compareTo(MAX_RETRY_WAIT) > 0 ? MAX_RETRY_WAIT : wait;
    }

    /** Nothing got through: the messages stay pending, and the peer gets only probes until it answers. */
    private void failed(OutboundRelationshipRecord relationship, List<UUID> ids, PeerFailure failure) {
        outbox.markFailed(ids, failure.detail());
        if (failure.kind() == PeerFailure.Kind.ENDED) return;
        var state = recordFailure(relationship.relationshipId(), failure);
        LOG.warn("Couldn't send to {} over {} ({}: {}); {} message(s) pending, probing again at {}", relationship.targetName(),
                relationship.relationshipId(), failure.observed() == null ? failure.kind() : failure.observed(), failure.detail(), ids.size(),
                state.nextProbeAt());
    }

    /** Numbers the messages being sent for the first time, after any being resent (which keep theirs), in order. */
    private List<PeeringOutboxStore.Pending> numbered(UUID relationshipId, List<PeeringOutboxStore.Pending> pending) {
        long unnumbered = pending.stream().filter(p -> p.deliverySequence() == null).count();
        if (unnumbered == 0) return pending;
        long next = peers.takeDeliverySequences(relationshipId, (int) unnumbered);
        List<PeeringOutboxStore.Pending> result = new ArrayList<>(pending.size());
        for (PeeringOutboxStore.Pending p : pending) {
            if (p.deliverySequence() == null) {
                outbox.assignDeliverySequence(p.id(), next);
                p = p.numbered(next++);
            }
            result.add(p);
        }
        return result;
    }

    private static final java.util.Set<Delivery.Kind> NOT_A_TYPE = java.util.EnumSet.of(Delivery.Kind.LINK_TYPE_LENT, Delivery.Kind.TYPE_WITHDRAWN,
            Delivery.Kind.LINK_MADE, Delivery.Kind.BINARY_LINKED, Delivery.Kind.DERIVED_LINKED, Delivery.Kind.ITEM_COPIED, Delivery.Kind.ITEM_SETTLED);

    // A file's bytes, sent on their own: the target says whether it lacks them, and gets them only then. Bytes that
    // don't match their description there are refused definitely (CONTENT_MISMATCH); a peer that can't be reached or is
    // down is the peer's state, not the file's, and the file goes again when it's back; anything else (a timeout
    // halfway through a large one, say) is tried again after growing waits.
    private void sendFile(OutboundRelationshipRecord relationship, PeeringContentOutboxStore.Unit unit) {
        Delivery.SentBinary binary = lending.getObject().sentBinary(unit.originItemId(), null, unit.binaryId());
        if (binary == null) { // gone here since: nothing to send, and what linked it will say so
            content.sent(unit.id());
            return;
        }
        PeerFailure peerFailure;
        String failure;
        try {
            PeeringClient.Response answer = offerFile(relationship, unit, binary);
            if (answer == null) return;
            peerFailure = PeerFailure.of(answer, objectMapper);
            failure = "HTTP " + answer.status();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            content.release(unit.id());
            return;
        } catch (Exception e) {
            peerFailure = PeerFailure.of(e);
            failure = peerFailure.detail();
        }
        fileNotSent(relationship, unit, binary, peerFailure, failure);
    }

    /**
     * Offers the file, and sends its bytes if the target lacks them. Null when that settled it (sent, there already, or
     * refused); otherwise the answer that didn't get through.
     */
    private PeeringClient.Response offerFile(OutboundRelationshipRecord relationship, PeeringContentOutboxStore.Unit unit, Delivery.SentBinary binary)
            throws IOException, InterruptedException {
        String subject = relationship.relationshipId().toString();
        PeeringClient.Response answer = client.post(relationship.targetUrl(), "/peering/v1/content-needed", subject, key(relationship),
                OutboundHandshake.targetKey(relationship), objectMapper.writeValueAsString(List.of(binary)));
        if (!answer.ok()) return answer;
        if (!objectMapper.readValue(answer.body(), ContentNeeded.class).missing().contains(unit.binaryId())) {
            content.sent(unit.id()); // there already
            return null;
        }
        var bytes = lending.getObject().binaryContent(unit.binaryId());
        if (bytes.isEmpty()) {
            content.refused(unit.id(), Delivery.Reason.FAILED, "Its content isn't here", clock.instant().plus(MAX_RETRY_WAIT));
            return null;
        }
        PeeringClient.Response stored;
        try (var in = bytes.get()) {
            stored = client.postContent(relationship.targetUrl(), "/peering/v1/contents", subject, key(relationship),
                    OutboundHandshake.targetKey(relationship), objectMapper.writeValueAsString(binary), in);
        }
        if (stored.ok()) {
            content.sent(unit.id());
            LOG.info("Sent binary {} ({} bytes) to {}", unit.binaryId(), binary.length(), relationship.targetName());
            return null;
        }
        if (stored.status() == 400) {
            content.refused(unit.id(), Delivery.Reason.CONTENT_MISMATCH, "A binary (" + size(binary.length()) + ") arrived at "
                    + relationship.targetName() + " not matching what was sent", null);
            problemsChanged();
            return null;
        }
        return stored;
    }

    private void fileNotSent(OutboundRelationshipRecord relationship, PeeringContentOutboxStore.Unit unit, Delivery.SentBinary binary, PeerFailure peerFailure,
                             String failure) {
        if (peerFailure.kind() != PeerFailure.Kind.UNREACHABLE || peerFailure.observed() != PeerFailure.Observed.TIMED_OUT
                && peerFailure.observed() != PeerFailure.Observed.OTHER) {
            // The peer's, not the file's: it gets probes, and the file goes when it's back.
            content.release(unit.id());
            if (peerFailure.kind() != PeerFailure.Kind.ENDED) recordFailure(relationship.relationshipId(), peerFailure);
            return;
        }
        Duration wait = retryWait(unit.refusals());
        content.refused(unit.id(), Delivery.Reason.FAILED, "A binary (" + size(binary.length()) + ") can't be sent: " + failure, clock.instant().plus(wait));
        if (unit.refusals() + 1 >= PeeringProblems.PERSISTS_AFTER_ATTEMPTS) problemsChanged();
        LOG.warn("Couldn't send binary {} ({} bytes) to {}: {}; trying again in {}s", unit.binaryId(), binary.length(), relationship.targetName(),
                failure, wait.toSeconds());
    }

    private static String size(long bytes) {
        if (bytes >= 1L << 30) return String.format("%.1f GB", bytes / (double) (1L << 30));
        if (bytes >= 1L << 20) return String.format("%.1f MB", bytes / (double) (1L << 20));
        return Math.max(1, bytes / 1024) + " KB";
    }


    record ContentNeeded(List<UUID> missing) {
    }

    /**
     * A copy's values are read now, as they are when sent (an item gone since has none: its reclaim follows); so are a
     * binary's description and a link's names.
     */
    private List<Delivery.Message> messages(List<PeeringOutboxStore.Pending> pending) {
        return pending.stream().map(this::message).toList();
    }

    private Delivery.Message message(PeeringOutboxStore.Pending p) {
        Delivery.Kind kind = p.kind();
        PeeringTypeLending lent = lending.getObject();
        return new Delivery.Message(p.deliverySequence(), kind, p.originTypeId(), p.originItemId(), lentType(p),
                kind == Delivery.Kind.LINK_TYPE_LENT ? objectMapper.readValue(p.payload(), Delivery.LentLinkType.class) : null,
                kind == Delivery.Kind.TYPE_WITHDRAWN ? objectMapper.readValue(p.payload(), Delivery.Withdrawal.class) : null,
                kind == Delivery.Kind.ITEM_COPIED || kind == Delivery.Kind.ITEM_UPDATED ? lent.lentValues(p.originTypeId(), p.originItemId()) : null,
                kind == Delivery.Kind.LINK_MADE ? lent.sentLink(objectMapper.readValue(p.payload(), PeeringOutboxStore.LinkEnds.class)) : null,
                binaryOf(p),
                kind == Delivery.Kind.DERIVED_LINKED
                        ? lent.sentDerivation(p.originItemId(), objectMapper.readValue(p.payload(), PeeringOutboxStore.DerivationEnds.class)) : null,
                null, arriving(p));
    }

    private Delivery.LentType lentType(PeeringOutboxStore.Pending p) {
        return p.payload() == null || NOT_A_TYPE.contains(p.kind()) ? null : objectMapper.readValue(p.payload(), Delivery.LentType.class);
    }

    private static Boolean arriving(PeeringOutboxStore.Pending p) {
        return p.kind() == Delivery.Kind.ITEM_COPIED && p.payload() != null && p.payload().contains("arriving") ? Boolean.TRUE : null;
    }

    /** BINARY_LINKED carries the binary and the copy holding it; BINARY_DESCRIBED, the binary alone. */
    private Delivery.SentBinary binaryOf(PeeringOutboxStore.Pending p) {
        if (p.kind() == Delivery.Kind.BINARY_LINKED) {
            return lending.getObject().sentBinaryLink(objectMapper.readValue(p.payload(), PeeringOutboxStore.BinaryLinkEnds.class));
        }
        return p.kind() == Delivery.Kind.BINARY_DESCRIBED ? lending.getObject().sentBinary(null, null, p.originItemId()) : null;
    }

    private PrivateKey key(OutboundRelationshipRecord relationship) {
        return keys.computeIfAbsent(relationship.relationshipId(), _ -> RequestSigning.decodePrivateKey(relationships.privateKey(relationship)));
    }

    /**
     * Drops what's cached for a relationship that has finished.
     *
     * @param relationshipId the relationship
     */
    public void forget(UUID relationshipId) {
        keys.remove(relationshipId);
        if (peers.clear(relationshipId)) problemsChanged();
    }

    @Override
    public void destroy() {
        background.shutdownNow();
        transferring.shutdownNow();
    }
}
