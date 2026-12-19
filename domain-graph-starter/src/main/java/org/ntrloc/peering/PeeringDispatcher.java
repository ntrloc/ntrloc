package org.ntrloc.peering;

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

import org.ntrloc.peering.PeeringRelationshipStore.Outbound;
import org.ntrloc.peering.PeeringRelationshipStore.OutboundStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

// Delivery (§11.4): asynchronous, from the outbox, over each accepted relationship. Runs on a poll and whenever nudged
// after a commit. Per relationship, one request at a time across the cluster (an advisory lock), carrying its pending
// messages in order, each numbered with its delivery sequence when first sent; the target applies them all before
// acknowledging, so a 2xx marks them delivered and anything else leaves them pending, to be sent again. A target that
// fails is backed off (1s doubling to 60s). One that refuses because the relationship is no longer accepted (403) has
// its status checked at once, so delivery stops.
//
// The outbox rows stay locked for the request's duration. Fine at tracer scale; a later version would claim them,
// commit, and send outside the transaction (§11.6).
class PeeringDispatcher implements DisposableBean {

    private static final Logger LOG = LoggerFactory.getLogger(PeeringDispatcher.class);
    private static final int BATCH = 100;
    private static final Duration MAX_BACKOFF = Duration.ofSeconds(60);

    private final PeeringRelationshipStore relationships;
    private final PeeringOutbox outbox;
    private final PeeringClient client;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<OutboundRelationships> outboundRelationships;
    private final ObjectProvider<PeeringTypeLending> lending;
    private final Map<UUID, PrivateKey> keys = new ConcurrentHashMap<>();
    private final Clock clock = Clock.systemUTC();
    private final Map<UUID, Backoff> backoffs = new ConcurrentHashMap<>();
    private final ReentrantLock running = new ReentrantLock();
    private final AtomicBoolean nudged = new AtomicBoolean();
    private final ExecutorService background = Executors.newSingleThreadExecutor(Thread.ofVirtual().name("peering-dispatch").factory());

    private record Backoff(int failures, Instant until) {
    }

    PeeringDispatcher(PeeringRelationshipStore relationships, PeeringOutbox outbox, PeeringClient client, TransactionTemplate transactions,
                      ObjectMapper objectMapper, ObjectProvider<OutboundRelationships> outboundRelationships,
                      ObjectProvider<PeeringTypeLending> lending) {
        this.lending = lending;
        this.relationships = relationships;
        this.outbox = outbox;
        this.client = client;
        this.transactions = transactions;
        this.objectMapper = objectMapper;
        this.outboundRelationships = outboundRelationships;
    }

    /** Deliver soon, without waiting for the next poll. Nudges arriving while one is pending are folded into it. */
    void nudge() {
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

    void dispatchAll() {
        if (!running.tryLock()) {
            nudge(); // one run at a time on this node; go again once it's done
            return;
        }
        try {
            for (Outbound relationship : relationships.outbound(OutboundStatus.ACCEPTED)) {
                Backoff backoff = backoffs.get(relationship.relationshipId());
                if (backoff != null && clock.instant().isBefore(backoff.until())) continue;
                while (dispatch(relationship)) {
                    // full batches: keep going until the target is caught up or fails
                }
            }
        } finally {
            running.unlock();
        }
    }

    // One request's worth over one relationship. True when a full batch went, so there may be more.
    private boolean dispatch(Outbound relationship) {
        UUID id = relationship.relationshipId();
        Result result = transactions.execute(_ -> {
            if (!outbox.tryLockRelationship(id)) return Result.IDLE; // another node is delivering over it
            List<PeeringOutbox.Pending> pending = numbered(id, outbox.lockPending(id, BATCH));
            if (pending.isEmpty()) return Result.IDLE;
            var ids = pending.stream().map(PeeringOutbox.Pending::id).toList();
            Attempt attempt = send(relationship, pending);
            if (attempt.failure() == null) {
                outbox.markDelivered(ids);
                backoffs.remove(id);
                LOG.info("Delivered {} message(s) to {} over {}", pending.size(), relationship.targetName(), id);
                return pending.size() == BATCH ? Result.MORE : Result.IDLE;
            }
            backOff(relationship, ids, attempt.failure());
            return attempt.refused() ? Result.REFUSED : Result.IDLE;
        });
        if (result == Result.REFUSED) {
            background.execute(() -> outboundRelationships.getObject().check(id));
        }
        return result == Result.MORE;
    }

    private enum Result { IDLE, MORE, REFUSED }

    // How sending went: failure null if the target applied it all; refused if it said the relationship isn't accepted.
    private record Attempt(@org.springframework.lang.Nullable String failure, boolean refused) {
    }

    private Attempt send(Outbound relationship, List<PeeringOutbox.Pending> pending) {
        UUID id = relationship.relationshipId();
        try {
            List<Delivery.Message> messages = messages(pending);
            pushContent(relationship, messages);
            PeeringClient.Response response = client.post(relationship.targetUrl(), "/peering/v1/deliveries", id.toString(), key(relationship),
                    OutboundRelationships.targetKey(relationship), objectMapper.writeValueAsString(new Delivery.Batch(messages)));
            if (response.ok()) return new Attempt(null, false);
            return new Attempt("HTTP " + response.status() + ": " + OutboundRelationships.abbreviate(response.body()), response.status() == 403);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Attempt("interrupted", false);
        } catch (Exception e) {
            return new Attempt(PeeringClient.describe(e), false);
        }
    }

    // Left pending, to be sent again once the relationship's backoff (1s doubling to MAX_BACKOFF) has passed.
    private void backOff(Outbound relationship, List<UUID> ids, String failure) {
        UUID id = relationship.relationshipId();
        outbox.markFailed(ids, failure);
        Backoff previous = backoffs.get(id);
        int failures = previous == null ? 1 : previous.failures() + 1;
        Duration wait = Duration.ofSeconds(1L << Math.min(failures - 1, 6));
        if (wait.compareTo(MAX_BACKOFF) > 0) wait = MAX_BACKOFF;
        backoffs.put(id, new Backoff(failures, clock.instant().plus(wait)));
        LOG.warn("Delivery to {} over {} failed ({}); {} message(s) pending, retrying in {}s", relationship.targetName(), id, failure,
                ids.size(), wait.toSeconds());
    }

    // Numbers the messages being sent for the first time, after any being resent (which keep theirs), in order.
    private List<PeeringOutbox.Pending> numbered(UUID relationshipId, List<PeeringOutbox.Pending> pending) {
        long unnumbered = pending.stream().filter(p -> p.deliverySequence() == null).count();
        if (unnumbered == 0) return pending;
        long next = relationships.takeDeliverySequences(relationshipId, (int) unnumbered);
        List<PeeringOutbox.Pending> result = new ArrayList<>(pending.size());
        for (PeeringOutbox.Pending p : pending) {
            if (p.deliverySequence() == null) {
                outbox.assignDeliverySequence(p.id(), next);
                p = new PeeringOutbox.Pending(p.id(), next++, p.kind(), p.originTypeId(), p.originItemId(), p.payload());
            }
            result.add(p);
        }
        return result;
    }

    private static final java.util.Set<Delivery.Kind> NOT_A_TYPE = java.util.EnumSet.of(Delivery.Kind.LINK_TYPE_LENT, Delivery.Kind.TYPE_WITHDRAWN,
            Delivery.Kind.LINK_MADE, Delivery.Kind.BINARY_LINKED, Delivery.Kind.DERIVED_LINKED);

    // The content a batch's binaries need, pushed first (materialized-proxies-design §9.10): the target says which it
    // lacks, and gets only those, one request each. Fails the delivery if any doesn't go.
    private void pushContent(Outbound relationship, List<Delivery.Message> messages) throws Exception {
        Map<UUID, Delivery.SentBinary> needed = new java.util.LinkedHashMap<>();
        for (Delivery.Message m : messages) {
            if (m.kind() == Delivery.Kind.BINARY_LINKED && m.binary() != null) needed.putIfAbsent(m.binary().binaryId(), m.binary());
            if (m.kind() == Delivery.Kind.DERIVED_LINKED && m.derivation() != null) { // each end before what's made from it
                needed.putIfAbsent(m.derivation().a().binaryId(), m.derivation().a());
                needed.putIfAbsent(m.derivation().b().binaryId(), m.derivation().b());
            }
        }
        if (needed.isEmpty()) return;
        String subject = relationship.relationshipId().toString();
        PeeringClient.Response answer = client.post(relationship.targetUrl(), "/peering/v1/content-needed", subject, key(relationship),
                OutboundRelationships.targetKey(relationship), objectMapper.writeValueAsString(List.copyOf(needed.values())));
        if (!answer.ok()) throw new IllegalStateException("asking which content is needed: HTTP " + answer.status() + ": " + OutboundRelationships.abbreviate(answer.body()));
        List<UUID> missing = objectMapper.readValue(answer.body(), ContentNeeded.class).missing();
        for (UUID binaryId : missing) {
            Delivery.SentBinary binary = needed.get(binaryId);
            if (binary == null) continue;
            var content = lending.getObject().binaryContent(binaryId)
                    .orElseThrow(() -> new IllegalStateException("binary " + binaryId + "'s content isn't here"));
            try (content) {
                PeeringClient.Response stored = client.postContent(relationship.targetUrl(), "/peering/v1/contents", subject, key(relationship),
                        OutboundRelationships.targetKey(relationship), objectMapper.writeValueAsString(binary), content);
                if (!stored.ok()) throw new IllegalStateException("pushing binary " + binaryId + ": HTTP " + stored.status() + ": "
                        + OutboundRelationships.abbreviate(stored.body()));
            }
            LOG.info("Pushed binary {} ({} bytes) to {}", binaryId, binary.length(), relationship.targetName());
        }
    }

    record ContentNeeded(List<UUID> missing) {
    }

    // A copy's values are read now, as they are when sent (an item gone since has none: its reclaim follows); so are a
    // binary's description and a link's names.
    private List<Delivery.Message> messages(List<PeeringOutbox.Pending> pending) {
        return pending.stream().map(p -> new Delivery.Message(p.deliverySequence(), p.kind(), p.originTypeId(), p.originItemId(),
                p.payload() == null || NOT_A_TYPE.contains(p.kind()) ? null : objectMapper.readValue(p.payload(), Delivery.LentType.class),
                p.kind() == Delivery.Kind.LINK_TYPE_LENT ? objectMapper.readValue(p.payload(), Delivery.LentLinkType.class) : null,
                p.kind() == Delivery.Kind.TYPE_WITHDRAWN ? objectMapper.readValue(p.payload(), Delivery.Withdrawal.class) : null,
                p.kind() == Delivery.Kind.ITEM_COPIED || p.kind() == Delivery.Kind.ITEM_UPDATED
                        ? lending.getObject().lentValues(p.originTypeId(), p.originItemId()) : null,
                p.kind() == Delivery.Kind.LINK_MADE
                        ? lending.getObject().sentLink(objectMapper.readValue(p.payload(), PeeringOutbox.LinkEnds.class)) : null,
                binaryOf(p),
                p.kind() == Delivery.Kind.DERIVED_LINKED
                        ? lending.getObject().sentDerivation(p.originItemId(), objectMapper.readValue(p.payload(), PeeringOutbox.DerivationEnds.class))
                        : null)).toList();
    }

    // BINARY_LINKED carries the binary and the copy holding it; BINARY_DESCRIBED, the binary alone.
    private Delivery.SentBinary binaryOf(PeeringOutbox.Pending p) {
        if (p.kind() == Delivery.Kind.BINARY_LINKED) {
            return lending.getObject().sentBinaryLink(objectMapper.readValue(p.payload(), PeeringOutbox.BinaryLinkEnds.class));
        }
        return p.kind() == Delivery.Kind.BINARY_DESCRIBED ? lending.getObject().sentBinary(null, null, p.originItemId()) : null;
    }

    private PrivateKey key(Outbound relationship) {
        return keys.computeIfAbsent(relationship.relationshipId(), _ -> RequestSigning.decodePrivateKey(relationship.privateKey()));
    }

    /** Drops what's cached for a relationship that has finished. */
    void forget(UUID relationshipId) {
        keys.remove(relationshipId);
        backoffs.remove(relationshipId);
    }

    @Override
    public void destroy() {
        background.shutdownNow();
    }
}
