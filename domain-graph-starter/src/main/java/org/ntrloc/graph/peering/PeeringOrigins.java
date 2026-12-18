package org.ntrloc.graph.peering;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Reading what's foreign: which local item types are lent by another domain, and which local items are
 * proxies for items there. Open to anything in the domain (projection, write guards, the UI); with no
 * peering implementation installed, nothing is ever foreign.
 */
public interface PeeringOrigins {

    Optional<ForeignOrigin> typeOrigin(UUID itemTypeId);

    default boolean isForeignType(UUID itemTypeId) {
        return typeOrigin(itemTypeId).isPresent();
    }

    Optional<UUID> localTypeId(ForeignOrigin origin);

    /** How a lent type is held here (§11.12); empty for a local type. */
    Optional<LentKind> kind(UUID itemTypeId);

    /** A lent type whose items are never held here (REFERENCED): only read and searched at their source. */
    default boolean isReferenced(UUID itemTypeId) {
        return kind(itemTypeId).filter(LentKind.REFERENCED::equals).isPresent();
    }

    /** A lent type whose items are held here as copies (MATERIALIZED): read and searched here, like a local type's. */
    default boolean isMaterialized(UUID itemTypeId) {
        return kind(itemTypeId).filter(LentKind.MATERIALIZED::equals).isPresent();
    }

    Optional<ForeignOrigin> itemOrigin(UUID itemId);

    default boolean isProxy(UUID itemId) {
        return itemOrigin(itemId).isPresent();
    }

    /** The origins of whichever of these items are proxies; items that aren't are simply absent. Batched, for projections. */
    Map<UUID, ForeignOrigin> itemOrigins(Collection<UUID> itemIds);

    Optional<UUID> localItemId(ForeignOrigin origin);

    /** The local proxies of items that came from this source. */
    List<UUID> proxiesFrom(String source);

    /** The lent item types that came from this source and are still in the schema (not removed). */
    List<UUID> lentTypesFrom(String source);
}
