/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.outbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.PeeringCommitObserver;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.inventory.item.ledger.BinaryLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.BinaryLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemDeleteEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore.OutboundStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

// Capture (§11.4): inside the committing transaction, turns this domain's own changes into outbox rows for each
// accepted relationship whose lent types they concern. Cheap by design -- no network -- and once the transaction has
// committed, nudges the dispatcher so delivery doesn't wait for its next poll. Creates and deletes of lent types' items
// (each create as a placeholder or a copy, as its type is lent); for an item sent as a copy, changes to its values too.
// No values are written here: they're read when they're sent, so a copy always gets them as they are then.
public class PeeringOutboxObserver implements PeeringCommitObserver {

    private final PeeringRelationshipService relationships;
    private final PeeringOutboxStore outbox;
    private final PeeringDispatcher dispatcher;

    private final org.springframework.beans.factory.ObjectProvider<PeeringTypeLending> lending;

    public PeeringOutboxObserver(PeeringRelationshipService relationships, PeeringOutboxStore outbox, PeeringDispatcher dispatcher,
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
            for (LedgerEntry entry : entries) enqueued |= enqueueItemChange(id, lentTypes, entry);
            // Links after items, so an item made with its links is already queued (§9.9).
            Set<UUID> lentLinkTypes = entries.stream().anyMatch(ItemLinkCreateEntry.class::isInstance) ? outbox.lentLinkTypes(id) : Set.of();
            for (LedgerEntry entry : entries) enqueued |= enqueueLinkChange(id, lentTypes, lentLinkTypes, entry);
            // Each copy made: what went with it is its arrival group, which its ITEM_SETTLED ends (operational problems §3.7).
            for (LedgerEntry entry : entries) {
                if (entry instanceof ItemCreateEntry e && lentTypes.get(e.itemTypeId()) == PeeringOutboxStore.Sent.MATERIALIZED) {
                    outbox.enqueueSettled(id, e.itemTypeId(), e.itemId());
                }
            }
        }
        nudgeAfterCommit(enqueued);
    }

    // Whether the change to an item went into the outbox.
    private boolean enqueueItemChange(UUID id, Map<UUID, PeeringOutboxStore.Sent> lentTypes, LedgerEntry entry) {
        switch (entry) {
            case ItemCreateEntry e when lentTypes.containsKey(e.itemTypeId()) -> {
                boolean copy = lentTypes.get(e.itemTypeId()) == PeeringOutboxStore.Sent.MATERIALIZED;
                outbox.enqueue(id, copy ? Delivery.Kind.ITEM_COPIED : Delivery.Kind.ITEM_CREATED, e.itemTypeId(), e.itemId(),
                        copy ? PeeringOutboxStore.ARRIVING : null);
                return true;
            }
            case ItemUpdateEntry e when !e.properties().isEmpty() -> {
                UUID typeId = outbox.typeOfSent(id, e.itemId());
                if (typeId == null || lentTypes.get(typeId) != PeeringOutboxStore.Sent.MATERIALIZED) return false;
                outbox.enqueue(id, Delivery.Kind.ITEM_UPDATED, typeId, e.itemId(), null);
                return true;
            }
            case ItemDeleteEntry e -> {
                // The type isn't readable any more (the row is gone); the create recorded it.
                UUID typeId = outbox.typeOfSent(id, e.itemId());
                if (typeId == null || !lentTypes.containsKey(typeId)) return false; // withdrawn (§11.13): its proxy's gone already
                outbox.enqueue(id, Delivery.Kind.ITEM_RECLAIMED, typeId, e.itemId(), null);
                return true;
            }
            default -> {
                return false; // not lent, or not a change that's sent
            }
        }
    }

    // Whether the change to a link, or a copy's binary link (§9.10), went into the outbox.
    private boolean enqueueLinkChange(UUID id, Map<UUID, PeeringOutboxStore.Sent> lentTypes, Set<UUID> lentLinkTypes, LedgerEntry entry) {
        switch (entry) {
            case ItemLinkCreateEntry e when lentLinkTypes.contains(e.linkTypeId())
                    && heldThere(id, lentTypes, e.endpointA().itemId(), e.endpointB().itemId()) -> {
                outbox.enqueueLink(id, e.linkTypeId(), e.linkId(), new PeeringOutboxStore.LinkEnds(e.endpointA().itemId(),
                        e.endpointA().perspectiveId(), e.endpointB().itemId(), e.endpointB().perspectiveId()));
                return true;
            }
            case ItemLinkDeleteEntry e -> {
                var linkType = outbox.typeOfSentLink(id, e.linkId());
                linkType.ifPresent(type -> outbox.enqueue(id, Delivery.Kind.LINK_REMOVED, type, e.linkId(), null));
                return linkType.isPresent();
            }
            case BinaryLinkCreateEntry e -> {
                UUID typeId = outbox.typeOfSent(id, e.itemId());
                if (typeId == null || lentTypes.get(typeId) != PeeringOutboxStore.Sent.MATERIALIZED) return false;
                lending.getObject().sendBinaryLink(id, typeId, e.linkId(), e.itemId(), e.perspectiveId(), e.binaryId());
                return true;
            }
            case BinaryLinkDeleteEntry e -> {
                var typeId = outbox.typeOfSentBinaryLink(id, e.linkId());
                typeId.ifPresent(type -> outbox.enqueue(id, Delivery.Kind.BINARY_UNLINKED, type, e.linkId(), null));
                return typeId.isPresent();
            }
            default -> {
                return false; // not a link
            }
        }
    }

    // A link is held at the target when both its ends were sent there and at least one went as a copy (§9.9).
    private boolean heldThere(UUID relationshipId, Map<UUID, PeeringOutboxStore.Sent> lentTypes, UUID itemA, UUID itemB) {
        UUID typeA = outbox.typeOfSent(relationshipId, itemA);
        UUID typeB = outbox.typeOfSent(relationshipId, itemB);
        if (typeA == null || typeB == null || !lentTypes.containsKey(typeA) || !lentTypes.containsKey(typeB)) return false;
        return lentTypes.get(typeA) == PeeringOutboxStore.Sent.MATERIALIZED || lentTypes.get(typeB) == PeeringOutboxStore.Sent.MATERIALIZED;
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
