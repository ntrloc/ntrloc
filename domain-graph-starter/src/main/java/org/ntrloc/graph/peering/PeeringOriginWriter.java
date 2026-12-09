package org.ntrloc.graph.peering;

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

    /** Maps a local item id, minted by the receiver, to the foreign item it's a proxy for. Fails if either side is already mapped. */
    void recordItemOrigin(UUID itemId, ForeignOrigin origin);

    /** Forgets a proxy's mapping, when the proxy itself is deleted. Nothing happens if itemId isn't a proxy. */
    void forgetItemOrigin(UUID itemId);
}
