/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import java.util.UUID;

/**
 * Recording what's foreign. For a peering implementation's receiver, in the same transaction as the
 * write that creates the lent item type or proxy item, so the mapping and the thing never disagree.
 */
public interface PeeringOriginWriter {

    /**
     * Marks a local item type as lent by origin. Fails if either side is already mapped to something else.
     *
     * @param itemTypeId the local type
     * @param origin where it came from
     */
    default void recordTypeOrigin(UUID itemTypeId, ForeignOrigin origin) {
        recordTypeOrigin(itemTypeId, origin, LentKind.PLACEHOLDER);
    }

    /**
     * As recordTypeOrigin(itemTypeId, origin), held here as kind says.
     *
     * @param itemTypeId the local type
     * @param origin where it came from
     * @param kind how it's held here
     */
    void recordTypeOrigin(UUID itemTypeId, ForeignOrigin origin, LentKind kind);

    /**
     * A lent type's kind changes: a placeholder type withdrawn to referenced, or a referenced one now sent.
     *
     * @param itemTypeId the local type
     * @param kind its new kind
     */
    void setTypeKind(UUID itemTypeId, LentKind kind);

    /**
     * A lent type that was removed here is lent again, and made anew: its origin now maps to the new local type, as
     * kind says.
     *
     * @param origin where it came from
     * @param itemTypeId the new local type
     * @param kind how it's held here
     */
    void remapTypeOrigin(ForeignOrigin origin, UUID itemTypeId, LentKind kind);

    /**
     *  Marks a local trait as lent by origin: one a copy's type is built on. Fails if either side is already mapped.
     *
     * @param traitId the local trait
     * @param origin where it came from
     */
    void recordTraitOrigin(UUID traitId, ForeignOrigin origin);

    /**
     * A lent trait that was removed here is lent again, and made anew: its origin now maps to the new local trait.
     *
     * @param origin where it came from
     * @param traitId the new local trait
     */
    void remapTraitOrigin(ForeignOrigin origin, UUID traitId);

    /**
     * Marks a local property of a lent type or trait as standing for origin, replacing whatever either was mapped to
     * before: a property the source moved, or one first matched by name.
     *
     * @param propertyId the local property
     * @param origin the property at the source
     */
    void recordPropertyOrigin(UUID propertyId, ForeignOrigin origin);

    /**
     * Maps a local link id, minted by the receiver, to the foreign link it stands for.
     *
     * @param linkId the local link
     * @param origin the link at the source
     */
    void recordLinkOrigin(UUID linkId, ForeignOrigin origin);

    /**
     * Forgets a received link's mapping, when the link itself is deleted.
     *
     * @param linkId the local link
     */
    void forgetLinkOrigin(UUID linkId);

    /**
     * Maps a local item id, minted by the receiver, to the foreign item it's a proxy for. Fails if either side is already mapped.
     *
     * @param itemId the local proxy
     * @param origin the foreign item
     */
    void recordItemOrigin(UUID itemId, ForeignOrigin origin);

    /**
     * Forgets a proxy's mapping, when the proxy itself is deleted. Nothing happens if itemId isn't a proxy.
     *
     * @param itemId the local item
     */
    void forgetItemOrigin(UUID itemId);
}
