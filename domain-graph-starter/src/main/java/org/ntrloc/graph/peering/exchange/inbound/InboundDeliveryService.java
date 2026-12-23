package org.ntrloc.graph.peering.exchange.inbound;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.ntrloc.graph.configuration.peering.InboundRelationshipRecord;
import org.ntrloc.graph.configuration.peering.PeerPrincipals;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.InboundStatus;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.inventory.item.WithheldItems;
import org.ntrloc.graph.inventory.item.mutation.MutationValidationException;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.ntrloc.graph.peering.exchange.outbound.LentDefinitions;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a source delivers over an accepted relationship (§11.7; docs/ntrloc-operational-problems-design.md §3.6, core
 * repo): messages applied in order, each in its own transaction with the record that it was, and answered for one by
 * one, applied or refused with a reason. One already applied is answered as applied without applying it again, so a
 * resend or a replay changes nothing. Also the bytes of copies' binaries (§9.10).
 */
public class InboundDeliveryService {

    private static final String NOT_LENT_OVER = ", which hasn't been lent over ";

    private static final Logger LOG = LoggerFactory.getLogger(InboundDeliveryService.class);

    private final PeeringRelationshipService relationships;
    private final ProxyReceiver receiver;
    private final PeeringOrigins origins;
    private final PeerPrincipals peerPrincipals;
    private final @Nullable HeldCopies copies;
    private final String domainName;
    private final TransactionTemplate transactions;
    private final InboundRefusalService refusals;
    private final WithheldItems withheld;
    private final InboundStateStore states;

    // A message that can't be applied here, and why (UNKNOWN_MESSAGE: a kind this domain doesn't know).
    private static final class Unapplicable extends RuntimeException {
        private final Delivery.Reason reason;

        Unapplicable(Delivery.Reason reason, String message) {
            super(message);
            this.reason = reason;
        }
    }

    public InboundDeliveryService(PeeringRelationshipService relationships, ProxyReceiver receiver, PeeringOrigins origins, PeerPrincipals peerPrincipals,
                                  @Nullable HeldCopies copies, String domainName, TransactionTemplate transactions, InboundRefusalService refusals,
                                  WithheldItems withheld, InboundStateStore states) {
        this.relationships = relationships;
        this.receiver = receiver;
        this.origins = origins;
        this.peerPrincipals = peerPrincipals;
        this.copies = copies;
        this.domainName = domainName;
        this.transactions = transactions;
        this.refusals = refusals;
        this.withheld = withheld;
        this.states = states;
    }

    /** Applies a batch of messages, answering for each. */
    public Delivery.Outcome receive(InboundRelationshipRecord relationship, Delivery.Batch batch) {
        if (relationship.status() != InboundStatus.ACCEPTED) {
            throw new PeeringException(403, "This relationship is " + relationship.status().name().toLowerCase());
        }
        NtrlocPrincipal peer = peerPrincipals.forRelationship(relationship);
        Set<Long> already = states.appliedAmong(relationship.id(), batch.messages().stream().map(Delivery.Message::sequence).toList());
        List<Long> applied = new ArrayList<>();
        List<Delivery.Refused> refused = new ArrayList<>();
        Set<Long> notApplied = new HashSet<>();
        for (Delivery.Message message : batch.messages()) {
            if (already.contains(message.sequence())) {
                applied.add(message.sequence());
            } else if (message.after() != null && message.after().stream().anyMatch(notApplied::contains)) {
                refused.add(new Delivery.Refused(message.sequence(), Delivery.Reason.WAITING, "Waits for an earlier change that wasn't applied"));
                notApplied.add(message.sequence());
            } else {
                Delivery.Refused refusal = applyOne(relationship, peer, message);
                if (refusal == null) {
                    applied.add(message.sequence());
                } else {
                    refused.add(refusal);
                    notApplied.add(message.sequence());
                }
            }
        }
        states.recordReceived(relationship.id());
        LOG.info("Received {} message(s) from '{}' over {}: {} applied ({} already), {} not", batch.messages().size(), relationship.requesterName(),
                relationship.id(), applied.size(), already.size(), refused.size());
        return new Delivery.Outcome(applied, refused);
    }

    /** Which of these binaries' content this domain lacks (§9.10), by their ids at the source. */
    public List<UUID> missingContent(InboundRelationshipRecord relationship, List<Delivery.SentBinary> binaries) {
        String source = accepted(relationship).id().toString();
        HeldCopies held = copies();
        return binaries.stream().filter(b -> !held.holdsContent(source, b)).map(Delivery.SentBinary::binaryId).toList();
    }

    /**
     * A copy's binary's bytes, pushed (§9.10): checked against its description, which names their hash and length, as
     * they're read, and kept only if they match.
     */
    public void receiveContent(InboundRelationshipRecord relationship, Delivery.SentBinary binary, InputStream content) throws IOException {
        accepted(relationship);
        HeldCopies held = copies();
        // Readable by this process alone, wherever the temporary directory is.
        Path file = Files.createTempFile("peering-content-", ".bin", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            // Length and SHA-256 identify the content; storing it computes its other hashes from the bytes themselves.
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            long length;
            try (var in = new DigestInputStream(content, sha256)) {
                length = Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            }
            if (length != binary.length() || !HexFormat.of().formatHex(sha256.digest()).equalsIgnoreCase(binary.sha256())) {
                throw new PeeringException(400, "The content doesn't match its description");
            }
            try (var in = Files.newInputStream(file)) {
                held.receiveContent(relationship.id().toString(), binary, in);
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static InboundRelationshipRecord accepted(InboundRelationshipRecord relationship) {
        if (relationship.status() != InboundStatus.ACCEPTED) throw new PeeringException(403, "This relationship isn't accepted");
        return relationship;
    }

    // Applies one message in its own transaction: null if it was, otherwise why not.
    private @Nullable Delivery.Refused applyOne(InboundRelationshipRecord relationship, NtrlocPrincipal peer, Delivery.Message message) {
        // Revoked while this batch was being applied: stop, and give back anything applied alongside the release.
        InboundRelationshipRecord current = relationships.inbound(relationship.id()).orElseThrow();
        if (current.status() != InboundStatus.ACCEPTED) {
            relationships.release(current, peer);
            throw new PeeringException(403, "This relationship is " + current.status().name().toLowerCase());
        }
        try {
            transactions.executeWithoutResult(_ -> {
                apply(relationship.id(), message, peer);
                states.recordApplied(relationship.id(), message.sequence());
            });
            refusals.applied(relationship.id(), message);
            return null;
        } catch (RuntimeException e) {
            Delivery.Refused refusal = refusal(message, e, relationship);
            refusals.refused(relationship.id(), message, refusal);
            return refusal;
        }
    }

    // Why a message wasn't applied, as a reason and in words for an admin on either side, naming the source domain, not
    // the relationship id core's own messages know it by. Anything unexpected is FAILED: logged in full, worth retrying.
    private Delivery.Refused refusal(Delivery.Message message, RuntimeException e, InboundRelationshipRecord relationship) {
        Delivery.Reason reason;
        String text;
        switch (e) {
            case Unapplicable u -> {
                reason = u.reason;
                text = u.getMessage();
            }
            case LentNameTakenException taken -> {
                reason = Delivery.Reason.NAME_TAKEN;
                text = taken.getMessage();
            }
            case PeeringException p when p.status() == 422 -> {
                reason = Delivery.Reason.CANT_HOLD_COPIES;
                text = p.getMessage();
            }
            case PeeringException p -> {
                reason = Delivery.Reason.NOT_VALID;
                text = p.getMessage();
            }
            case MutationValidationException invalid -> {
                reason = Delivery.Reason.NOT_VALID;
                text = invalid.errors().stream().map(ValidationError::message).collect(Collectors.joining("; "));
            }
            default -> {
                reason = Delivery.Reason.FAILED;
                text = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
        }
        String id = relationship.id().toString();
        String named = "'" + relationship.requesterName() + "'";
        text = text.replace("source '" + id + "'", named).replace("'" + id + "'", named).replace(id, named);
        if (reason == Delivery.Reason.FAILED) {
            LOG.error("Applying {} {} from {} failed", message.kind(), message.sequence(), named, e);
        } else {
            LOG.warn("Refused {} {} from {}: {} ({})", message.kind(), message.sequence(), named, text, reason);
        }
        return new Delivery.Refused(message.sequence(), reason, text);
    }

    // Everything received over a relationship is recorded as coming from it: its id is the origin's source.
    private void apply(UUID relationshipId, Delivery.Message message, NtrlocPrincipal peer) {
        String source = relationshipId.toString();
        ForeignOrigin typeOrigin = new ForeignOrigin(source, message.originTypeId());
        switch (message.kind()) {
            case TYPE_LENT -> lendFlat(typeOrigin, message.type(), LentKind.PLACEHOLDER);
            case TYPE_MATERIALIZED -> copies().receiveType(typeOrigin, message.type(), peer);
            case TYPE_REACHABLE -> lendFlat(typeOrigin, message.type(), LentKind.REFERENCED);
            case TYPE_REDEFINED -> redefine(relationshipId, typeOrigin, message.type(), peer);
            case TYPE_WITHDRAWN -> withdraw(typeOrigin, message, peer);
            case LINK_TYPE_LENT -> lendLinkType(source, message);
            case ITEM_CREATED -> receiver.receive(new ForeignOrigin(source, message.originItemId()), itemType(typeOrigin, message), Map.of(), peer);
            case ITEM_COPIED -> receiveCopy(new ForeignOrigin(source, message.originItemId()), itemType(typeOrigin, message), message, peer);
            case ITEM_SETTLED -> origins.localItemId(new ForeignOrigin(source, message.originItemId())).ifPresent(withheld::show);
            case ITEM_UPDATED -> copies().update(new ForeignOrigin(source, message.originItemId()), values(message), peer);
            case ITEM_RECLAIMED -> {
                ForeignOrigin item = new ForeignOrigin(source, message.originItemId());
                origins.localItemId(item).ifPresent(withheld::show); // nothing left to withhold
                receiver.reclaim(item, peer);
            }
            case LINK_MADE -> copies().receiveLink(new ForeignOrigin(source, message.originItemId()),
                    new ForeignOrigin(source, message.link().itemA()), message.link().perspectiveA(),
                    new ForeignOrigin(source, message.link().itemB()), message.link().perspectiveB(), peer);
            // Gone here already if an end went before it: nothing to do.
            case LINK_REMOVED -> receiver.removeLink(new ForeignOrigin(source, message.originItemId()), peer);
            // A copy's binaries (§9.10); one gone at the source by the time this was sent has nothing to link.
            case BINARY_LINKED -> receiveBinaryLink(source, message, peer);
            case BINARY_UNLINKED -> receiver.removeBinaryLink(new ForeignOrigin(source, message.originItemId()), peer);
            case BINARY_DESCRIBED -> {
                if (message.binary() != null) copies().describe(source, message.binary());
            }
            case DERIVED_LINKED -> receiveDerivation(source, message, peer);
            case DERIVED_UNLINKED -> copies().removeDerivation(new ForeignOrigin(source, message.originItemId()));
            case UNKNOWN -> throw new Unapplicable(Delivery.Reason.UNKNOWN_MESSAGE,
                    "'" + domainName + "' runs a version of ntrloc that can't receive this kind of change; it needs upgrading");
        }
    }

    // A copy, withheld from users if it's arriving here for the first time and its source will say when all of it has
    // (ITEM_SETTLED, operational problems §3.7). One already here stays shown: what's added to it appears as it comes.
    private void receiveCopy(ForeignOrigin origin, UUID localTypeId, Delivery.Message message, NtrlocPrincipal peer) {
        boolean first = origins.localItemId(origin).isEmpty();
        copies().receive(origin, localTypeId, values(message), peer);
        if (first && Boolean.TRUE.equals(message.arriving())) {
            origins.localItemId(origin).ifPresent(item -> withheld.withhold(item, WithheldItems.ARRIVING));
        }
    }

    private void withdraw(ForeignOrigin typeOrigin, Delivery.Message message, NtrlocPrincipal peer) {
        String keptAs = message.withdrawal() == null ? null : message.withdrawal().keptAs();
        var removed = receiver.withdraw(typeOrigin, keptAs == null ? null : LentKind.valueOf(keptAs), peer);
        LOG.info("Type {} withdrawn over {}{}: removed {} proxies, {} links{}", message.originTypeId(), typeOrigin.source(),
                keptAs == null ? "" : " (kept as referenced)", removed.proxies(), removed.links(),
                removed.types().isEmpty() ? "" : ", type " + removed.types());
    }

    private void lendLinkType(String source, Delivery.Message message) {
        receiver.receiveLentLinkType(new CreateLinkDefinitionMutation(List.of(), message.linkType().perspectives().stream()
                .map(p -> new CreatePerspectiveDefinitionMutation(origins.localTypeId(new ForeignOrigin(source, p.originTypeId()))
                        .orElseThrow(() -> new IllegalStateException("Link type " + message.originTypeId() + " joins type " + p.originTypeId()
                                + NOT_LENT_OVER + source)),
                        p.name(), p.description(), p.minCardinality(), p.maxCardinality()))
                .toList()));
    }

    // The local type of an item sent over the relationship: its type has been lent over it first.
    private UUID itemType(ForeignOrigin typeOrigin, Delivery.Message message) {
        return origins.localTypeId(typeOrigin).orElseThrow(() -> new IllegalStateException(
                "Item " + message.originItemId() + " is of type " + message.originTypeId() + NOT_LENT_OVER + typeOrigin.source()));
    }

    private static Map<String, Object> values(Delivery.Message message) {
        return message.values() == null ? Map.of() : message.values();
    }

    private void receiveBinaryLink(String source, Delivery.Message message, NtrlocPrincipal peer) {
        if (message.binary() == null) return;
        copies().receiveBinaryLink(new ForeignOrigin(source, message.originItemId()), new ForeignOrigin(source, message.binary().itemId()),
                message.binary(), peer);
    }

    private void receiveDerivation(String source, Delivery.Message message, NtrlocPrincipal peer) {
        if (message.derivation() != null) copies().receiveDerivation(new ForeignOrigin(source, message.originItemId()), message.derivation(), peer);
    }

    // As it's held here: what's sent of its items doesn't change (§9.8). One no longer here has nothing to update.
    private void redefine(UUID relationshipId, ForeignOrigin typeOrigin, Delivery.LentType type, NtrlocPrincipal peer) {
        var kind = origins.localTypeId(typeOrigin).flatMap(origins::kind).orElse(null);
        if (kind == null) return;
        List<String> changes = kind == LentKind.MATERIALIZED ? copies().receiveType(typeOrigin, type, peer) : lendFlat(typeOrigin, type, kind);
        if (!changes.isEmpty()) {
            relationships.recordChanges(relationshipId, changes);
            LOG.info("Type {} changed at its source, over {}: {}", type.name(), typeOrigin.source(), changes);
        }
    }

    // A type lent flat (placeholders, referenced): made, or brought up to date if its properties carry their ids (§9.8).
    private List<String> lendFlat(ForeignOrigin typeOrigin, Delivery.LentType type, LentKind kind) {
        return receiver.lendType(typeOrigin, LentDefinitions.itemDefinition(type), kind, LentDefinitions.propertyOrigins(type.properties())).changes();
    }

    // Copies are held only where something can hold them (HeldCopies); nothing else here ever keeps a peer's values.
    private HeldCopies copies() {
        if (copies == null) throw new PeeringException(422, "This domain can't hold copies of what's lent to it");
        return copies;
    }
}
