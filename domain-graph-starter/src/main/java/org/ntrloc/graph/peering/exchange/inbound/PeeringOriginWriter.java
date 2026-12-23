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

    /** Marks a local item type as lent by origin. Fails if either side is already mapped to something else. */
    default void recordTypeOrigin(UUID itemTypeId, ForeignOrigin origin) {
        recordTypeOrigin(itemTypeId, origin, LentKind.PLACEHOLDER);
    }

    /** As recordTypeOrigin(itemTypeId, origin), held here as kind says (§11.12). */
    void recordTypeOrigin(UUID itemTypeId, ForeignOrigin origin, LentKind kind);

    /** A lent type's kind changes (§11.13): a placeholder type withdrawn to referenced, or a referenced one now sent. */
    void setTypeKind(UUID itemTypeId, LentKind kind);

    /**
     * A lent type that was removed here (withdrawn, §11.13) is lent again, and made anew: its origin now maps to the new
     * local type, as kind says.
     */
    void remapTypeOrigin(ForeignOrigin origin, UUID itemTypeId, LentKind kind);

    /** Marks a local trait as lent by origin: one a copy's type is built on (§9.7). Fails if either side is already mapped. */
    void recordTraitOrigin(UUID traitId, ForeignOrigin origin);

    /** A lent trait that was removed here is lent again, and made anew: its origin now maps to the new local trait. */
    void remapTraitOrigin(ForeignOrigin origin, UUID traitId);

    /**
     * Marks a local property of a lent type or trait as standing for origin (§9.8), replacing whatever either was mapped
     * to before: a property the source moved, or one first matched by name.
     */
    void recordPropertyOrigin(UUID propertyId, ForeignOrigin origin);

    /** Maps a local link id, minted by the receiver, to the foreign link it stands for (§9.9). */
    void recordLinkOrigin(UUID linkId, ForeignOrigin origin);

    /** Forgets a received link's mapping, when the link itself is deleted. */
    void forgetLinkOrigin(UUID linkId);

    /** Maps a local item id, minted by the receiver, to the foreign item it's a proxy for. Fails if either side is already mapped. */
    void recordItemOrigin(UUID itemId, ForeignOrigin origin);

    /** Forgets a proxy's mapping, when the proxy itself is deleted. Nothing happens if itemId isn't a proxy. */
    void forgetItemOrigin(UUID itemId);
}
