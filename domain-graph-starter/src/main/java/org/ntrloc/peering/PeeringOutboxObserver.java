package org.ntrloc.peering;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.db.partition.ledger.BinaryLinkCreateEntry;
import org.ntrloc.graph.db.partition.ledger.BinaryLinkDeleteEntry;
import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.db.partition.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.db.partition.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.db.partition.ledger.ItemDeleteEntry;
import org.ntrloc.graph.db.partition.ledger.ItemUpdateEntry;
import org.ntrloc.graph.db.partition.ledger.LedgerEntry;
import org.ntrloc.graph.peering.PeeringCommitObserver;
import org.ntrloc.peering.PeeringRelationshipStore.OutboundStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

// Capture (§11.4): inside the committing transaction, turns this domain's own changes into outbox rows for each
// accepted relationship whose lent types they concern. Cheap by design -- no network -- and once the transaction has
// committed, nudges the dispatcher so delivery doesn't wait for its next poll. Creates and deletes of lent types' items
// (each create as a placeholder or a copy, as its type is lent); for an item sent as a copy, changes to its values too.
// No values are written here: they're read when they're sent, so a copy always gets them as they are then.
class PeeringOutboxObserver implements PeeringCommitObserver {

    private final PeeringRelationshipStore relationships;
    private final PeeringOutbox outbox;
    private final PeeringDispatcher dispatcher;

    private final org.springframework.beans.factory.ObjectProvider<PeeringTypeLending> lending;

    PeeringOutboxObserver(PeeringRelationshipStore relationships, PeeringOutbox outbox, PeeringDispatcher dispatcher,
                          org.springframework.beans.factory.ObjectProvider<PeeringTypeLending> lending) {
        this.lending = lending;
        this.relationships = relationships;
        this.outbox = outbox;
        this.dispatcher = dispatcher;
    }

    @Override
    public void committed(UUID transactionId, UUID commitId, List<LedgerEntry> entries) {
        boolean enqueued = false;
        for (var relationship : relationships.outbound(OutboundStatus.ACCEPTED)) {
            UUID id = relationship.relationshipId();
            var lentTypes = outbox.lentTypes(id);
            if (lentTypes.isEmpty()) continue;
            for (LedgerEntry entry : entries) {
                switch (entry) {
                    case ItemCreateEntry e when lentTypes.containsKey(e.itemTypeId()) -> {
                        outbox.enqueue(id, lentTypes.get(e.itemTypeId()) == PeeringOutbox.Sent.MATERIALIZED
                                ? Delivery.Kind.ITEM_COPIED : Delivery.Kind.ITEM_CREATED, e.itemTypeId(), e.itemId(), null);
                        enqueued = true;
                    }
                    case ItemUpdateEntry e when !e.properties().isEmpty() -> {
                        UUID typeId = outbox.typeOfSent(id, e.itemId());
                        if (typeId != null && lentTypes.get(typeId) == PeeringOutbox.Sent.MATERIALIZED) {
                            outbox.enqueue(id, Delivery.Kind.ITEM_UPDATED, typeId, e.itemId(), null);
                            enqueued = true;
                        }
                    }
                    case ItemDeleteEntry e -> {
                        // The type isn't readable any more (the row is gone); the create recorded it.
                        UUID typeId = outbox.typeOfSent(id, e.itemId());
                        if (typeId != null && lentTypes.containsKey(typeId)) { // withdrawn (§11.13): its proxy's gone already
                            outbox.enqueue(id, Delivery.Kind.ITEM_RECLAIMED, typeId, e.itemId(), null);
                            enqueued = true;
                        }
                    }
                    default -> { /* not lent, or not a change that's sent */ }
                }
            }
            // Links after items, so an item made with its links is already queued (§9.9).
            Set<UUID> lentLinkTypes = null;
            for (LedgerEntry entry : entries) {
                switch (entry) {
                    case ItemLinkCreateEntry e -> {
                        if (lentLinkTypes == null) lentLinkTypes = outbox.lentLinkTypes(id);
                        if (lentLinkTypes.contains(e.linkTypeId()) && heldThere(id, lentTypes, e.endpointA().itemId(), e.endpointB().itemId())) {
                            outbox.enqueueLink(id, e.linkTypeId(), e.linkId(), new PeeringOutbox.LinkEnds(e.endpointA().itemId(),
                                    e.endpointA().perspectiveId(), e.endpointB().itemId(), e.endpointB().perspectiveId()));
                            enqueued = true;
                        }
                    }
                    case ItemLinkDeleteEntry e -> {
                        var linkType = outbox.typeOfSentLink(id, e.linkId());
                        if (linkType.isPresent()) {
                            outbox.enqueue(id, Delivery.Kind.LINK_REMOVED, linkType.get(), e.linkId(), null);
                            enqueued = true;
                        }
                    }
                    // A copy's binaries go with it (§9.10).
                    case BinaryLinkCreateEntry e -> {
                        UUID typeId = outbox.typeOfSent(id, e.itemId());
                        if (typeId != null && lentTypes.get(typeId) == PeeringOutbox.Sent.MATERIALIZED) {
                            outbox.enqueueBinaryLink(id, typeId, e.linkId(), e.itemId(), e.perspectiveId(), e.binaryId());
                            lending.getObject().sendDerived(id, typeId, e.binaryId());
                            enqueued = true;
                        }
                    }
                    case BinaryLinkDeleteEntry e -> {
                        var typeId = outbox.typeOfSentBinaryLink(id, e.linkId());
                        if (typeId.isPresent()) {
                            outbox.enqueue(id, Delivery.Kind.BINARY_UNLINKED, typeId.get(), e.linkId(), null);
                            enqueued = true;
                        }
                    }
                    default -> { /* not a link */ }
                }
            }
        }
        nudgeAfterCommit(enqueued);
    }

    // A link is held at the target when both its ends were sent there and at least one went as a copy (§9.9).
    private boolean heldThere(UUID relationshipId, java.util.Map<UUID, PeeringOutbox.Sent> lentTypes, UUID itemA, UUID itemB) {
        UUID typeA = outbox.typeOfSent(relationshipId, itemA), typeB = outbox.typeOfSent(relationshipId, itemB);
        if (typeA == null || typeB == null || !lentTypes.containsKey(typeA) || !lentTypes.containsKey(typeB)) return false;
        return lentTypes.get(typeA) == PeeringOutbox.Sent.MATERIALIZED || lentTypes.get(typeB) == PeeringOutbox.Sent.MATERIALIZED;
    }

    private void nudgeAfterCommit(boolean enqueued) {
        if (enqueued && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatcher.nudge();
                }
            });
        }
    }
}
