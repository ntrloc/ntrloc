/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.inbound.journal.BinaryLinkReceived;
import org.ntrloc.graph.peering.exchange.inbound.journal.BinaryLinkRemoved;
import org.ntrloc.graph.peering.exchange.inbound.journal.LinkReceived;
import org.ntrloc.graph.peering.exchange.inbound.journal.LinkRemoved;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReceived;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReclaimed;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReleased;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyUpdated;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import java.util.UUID;

import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;

/**
 * The only writer of proxies into the register: each call writes the journal entry, the register row and the origin
 * mapping in one transaction. Links, including links to proxies, go through the ledger.
 */
public interface JournalRegisterCoordinator {

    /**
     * Makes a lent item type: the local schema item a peer's items are proxied as, and its origin mapping, together.
     * Returns the local type id. The schema change itself is an ordinary one (SchemaService), recorded in its history.
     *
     * @param typeOrigin the type's origin
     * @param definition the type
     * @param kind how it's held here
     * @return the local type's id
     */
    UUID receiveType(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition, LentKind kind);

    /**
     * A lent type removed here and now lent again: made anew, and its origin mapped to the new type.
     *
     * @param typeOrigin the type's origin
     * @param definition the type
     * @param kind how it's held here
     * @return the new local type's id
     */
    UUID receiveTypeAgain(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition, LentKind kind);

    /**
     * A lent trait: one a copy's type is built on, made with its origin mapping. Returns the local trait id.
     *
     * @param traitOrigin the trait's origin
     * @param definition the trait
     * @return the local trait's id
     */
    UUID receiveTrait(ForeignOrigin traitOrigin, CreateTraitDefinitionMutation definition);

    /**
     * A lent trait removed here and now lent again: made anew, and its origin mapped to the new trait.
     *
     * @param traitOrigin the trait's origin
     * @param definition the trait
     * @return the new local trait's id
     */
    UUID receiveTraitAgain(ForeignOrigin traitOrigin, CreateTraitDefinitionMutation definition);

    /**
     * Removes a lent trait from the schema. No type may implement it any more. Its origin mapping stays.
     *
     * @param traitId the local trait
     */
    void releaseTrait(UUID traitId);

    /**
     * Maps lent types' and traits' local properties to the properties they stand for at the source.
     *
     * @param properties the properties' origins, by local property id
     */
    void recordPropertyOrigins(java.util.Map<UUID, ForeignOrigin> properties);

    /**
     * A lent type's kind changes. Going to REFERENCED, it must have no proxies left.
     *
     * @param itemTypeId the local type
     * @param kind its new kind
     */
    void changeKind(UUID itemTypeId, LentKind kind);

    /**
     * Makes the proxy: a fresh local item id, the register row, the origin mapping, the journal entry. Returns the id.
     *
     * @param entry what arrived
     * @param receivedBy the user the receiver writes as
     * @return the proxy's id
     */
    UUID receive(ProxyReceived entry, UUID receivedBy);

    /**
     * Gives a proxy new values, with the journal entry.
     *
     * @param entry what arrived
     * @param receivedBy the user the receiver writes as
     */
    void update(ProxyUpdated entry, UUID receivedBy);

    /**
     * Makes a received link: a fresh local link id, its register row between the two proxies, its origin mapping, the
     * journal entry. Returns the local id.
     *
     * @param entry what arrived
     * @param receivedBy the user the receiver writes as
     * @return the link's local id
     */
    UUID receiveLink(LinkReceived entry, UUID receivedBy);

    /**
     * Makes a received item–binary link, as receiveLink does an item link. Returns the local id.
     *
     * @param entry what arrived
     * @param receivedBy the user the receiver writes as
     * @return the link's local id
     */
    UUID receiveBinaryLink(BinaryLinkReceived entry, UUID receivedBy);

    /**
     * Removes a received item–binary link, leaving the BinaryLinkRemoved.
     *
     * @param entry what was removed
     * @param removedBy the user the receiver writes as
     */
    void removeBinaryLink(BinaryLinkRemoved entry, UUID removedBy);

    /**
     * Removes a received link and purges what was received about it, leaving the LinkRemoved.
     *
     * @param entry what was removed
     * @param removedBy the user the receiver writes as
     */
    void removeLink(LinkRemoved entry, UUID removedBy);

    /**
     * Removes the proxy and purges what was received about it, leaving a data-free ProxyReclaimed. The proxy must have
     * no links left: those are the ledger's to remove first (see ProxyReceiver.reclaim).
     *
     * @param entry what was reclaimed
     * @param receivedBy the user the receiver writes as
     */
    void reclaim(ProxyReclaimed entry, UUID receivedBy);

    /**
     * The same, when this domain gives the proxy back (the relationship it came over ended), leaving ProxyReleased.
     *
     * @param entry what was released
     * @param releasedBy the user the receiver writes as
     */
    void release(ProxyReleased entry, UUID releasedBy);

    /**
     * Removes a lent item type from the schema (an ordinary removal, recorded in its history). It must have no items
     * left. Its origin mapping stays, so it's still known as lent: a removed lent type can't be restored as a local
     * one.
     *
     * @param itemTypeId the local type
     */
    void releaseType(UUID itemTypeId);
}
