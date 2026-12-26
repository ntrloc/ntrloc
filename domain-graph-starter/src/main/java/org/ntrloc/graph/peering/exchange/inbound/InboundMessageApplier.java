/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.configuration.peering.PeeringSelfRecord;
import org.ntrloc.graph.configuration.peering.PeeringSelfService;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.inventory.item.WithheldItems;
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

/**
 * What each message a source delivers means here: a type lent, held or withdrawn; an item, a copy, a link, a binary
 * link received or removed. Everything received over a relationship is recorded as coming from it.
 */
public class InboundMessageApplier {

    private static final String NOT_LENT_OVER = ", which hasn't been lent over ";

    private static final Logger LOG = LoggerFactory.getLogger(InboundMessageApplier.class);

    private final PeeringRelationshipService relationships;
    private final ProxyReceiver receiver;
    private final PeeringOrigins origins;
    private final @Nullable HeldCopies copies;
    private final PeeringSelfService self;
    private final WithheldItems withheld;

    /** A message that can't be applied here, and why (UNKNOWN_MESSAGE: a kind this domain doesn't know). */
    static final class Unapplicable extends RuntimeException {
        final Delivery.Reason reason;

        Unapplicable(Delivery.Reason reason, String message) {
            super(message);
            this.reason = reason;
        }
    }

    /**
     * Creates the applier.
     *
     * @param relationships the relationships
     * @param receiver makes proxies and lent types
     * @param origins maps foreign things to local ones
     * @param copies holds copies; null where this domain can't
     * @param self this domain's peering identity
     * @param withheld copies withheld until they settle
     */
    public InboundMessageApplier(PeeringRelationshipService relationships, ProxyReceiver receiver, PeeringOrigins origins,
                                 @Nullable HeldCopies copies, PeeringSelfService self, WithheldItems withheld) {
        this.relationships = relationships;
        this.receiver = receiver;
        this.origins = origins;
        this.copies = copies;
        this.self = self;
        this.withheld = withheld;
    }

    /** Everything received over a relationship is recorded as coming from it: its id is the origin's source. */
    void apply(UUID relationshipId, Delivery.Message message, NtrlocPrincipal peer) {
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
            // A copy's binaries; one gone at the source by the time this was sent has nothing to link.
            case BINARY_LINKED -> receiveBinaryLink(source, message, peer);
            case BINARY_UNLINKED -> receiver.removeBinaryLink(new ForeignOrigin(source, message.originItemId()), peer);
            case BINARY_DESCRIBED -> {
                if (message.binary() != null) copies().describe(source, message.binary());
            }
            case DERIVED_LINKED -> receiveDerivation(source, message, peer);
            case DERIVED_UNLINKED -> copies().removeDerivation(new ForeignOrigin(source, message.originItemId()));
            case UNKNOWN -> throw new Unapplicable(Delivery.Reason.UNKNOWN_MESSAGE,
                    "'" + self.current().map(PeeringSelfRecord::name).orElse("This domain") + "' runs a version of ntrloc that can't receive this kind of change; it needs upgrading");
        }
    }

    /**
     * A copy, withheld from users if it's arriving here for the first time and its source will say when all of it has.
     * One already here stays shown: what's added to it appears as it comes.
     */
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

    /** The local type of an item sent over the relationship: its type has been lent over it first. */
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

    /** As it's held here: what's sent of its items doesn't change. One no longer here has nothing to update. */
    private void redefine(UUID relationshipId, ForeignOrigin typeOrigin, Delivery.LentType type, NtrlocPrincipal peer) {
        var kind = origins.localTypeId(typeOrigin).flatMap(origins::kind).orElse(null);
        if (kind == null) return;
        List<String> changes = kind == LentKind.MATERIALIZED ? copies().receiveType(typeOrigin, type, peer) : lendFlat(typeOrigin, type, kind);
        if (!changes.isEmpty()) {
            relationships.recordChanges(relationshipId, changes);
            LOG.info("Type {} changed at its source, over {}: {}", type.name(), typeOrigin.source(), changes);
        }
    }

    /** A type lent flat (placeholders, referenced): made, or brought up to date if its properties carry their ids. */
    private List<String> lendFlat(ForeignOrigin typeOrigin, Delivery.LentType type, LentKind kind) {
        return receiver.lendType(typeOrigin, LentDefinitions.itemDefinition(type), kind, LentDefinitions.propertyOrigins(type.properties())).changes();
    }

    /**
     * Copies are held only where something can hold them (HeldCopies); nothing else here ever keeps a peer's values.
     */
    private HeldCopies copies() {
        if (copies == null) throw new PeeringException(422, "This domain can't hold copies of what's lent to it");
        return copies;
    }
}
