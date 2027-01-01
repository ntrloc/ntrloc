/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reading what's foreign: which local item types are lent by another domain, and which local items are
 * proxies for items there. Open to anything in the domain (projection, write guards, the UI); with no
 * peering implementation installed, nothing is ever foreign.
 */
public interface PeeringOrigins {

    /**
     * Where a lent item type came from.
     *
     * @param itemTypeId the local item type
     * @return its origin, or empty for a local type
     */
    Optional<ForeignOrigin> typeOrigin(UUID itemTypeId);

    /**
     * Whether an item type is lent.
     *
     * @param itemTypeId the local item type
     * @return whether it came from another domain
     */
    default boolean isForeignType(UUID itemTypeId) {
        return typeOrigin(itemTypeId).isPresent();
    }

    /**
     * Every lent item type, in one read.
     *
     * @return the local ids of the item types that came from another domain
     */
    default Set<UUID> foreignTypeIds() {
        return Set.of();
    }

    /**
     * The local item type lent from an origin.
     *
     * @param origin where it came from
     * @return the local type's id, or empty if none is here
     */
    Optional<UUID> localTypeId(ForeignOrigin origin);

    /**
     * How a lent type is held here; empty for a local type.
     *
     * @param itemTypeId the local item type
     * @return how it's held, or empty
     */
    Optional<LentKind> kind(UUID itemTypeId);

    /**
     * A lent type whose items are never held here (REFERENCED): only read and searched at their source.
     *
     * @param itemTypeId the local item type
     * @return whether it's referenced
     */
    default boolean isReferenced(UUID itemTypeId) {
        return kind(itemTypeId).filter(LentKind.REFERENCED::equals).isPresent();
    }

    /**
     * A lent type whose items are held here as copies (MATERIALIZED): read and searched here, like a local type's.
     *
     * @param itemTypeId the local item type
     * @return whether it's materialized
     */
    default boolean isMaterialized(UUID itemTypeId) {
        return kind(itemTypeId).filter(LentKind.MATERIALIZED::equals).isPresent();
    }

    /**
     * Where a proxy's item came from.
     *
     * @param itemId the local item
     * @return its origin, or empty for a local item
     */
    Optional<ForeignOrigin> itemOrigin(UUID itemId);

    /**
     * Whether an item is a proxy.
     *
     * @param itemId the local item
     * @return whether it stands for an item at another domain
     */
    default boolean isProxy(UUID itemId) {
        return itemOrigin(itemId).isPresent();
    }

    /**
     * The origins of whichever of these items are proxies; items that aren't are simply absent. Batched, for projections.
     *
     * @param itemIds the local items
     * @return the origins of those that are proxies, by local id
     */
    Map<UUID, ForeignOrigin> itemOrigins(Collection<UUID> itemIds);

    /**
     * The local proxy of a foreign item.
     *
     * @param origin the foreign item
     * @return the proxy's id, or empty if none is here
     */
    Optional<UUID> localItemId(ForeignOrigin origin);

    /**
     * The local proxies of items that came from this source.
     *
     * @param source the source
     * @return the proxies' ids
     */
    List<UUID> proxiesFrom(String source);

    /**
     * The lent item types that came from this source and are still in the schema (not removed).
     *
     * @param source the source
     * @return the types' ids
     */
    List<UUID> lentTypesFrom(String source);

    /**
     * Where a lent trait came from: one a copy's type is built on. Empty for a local trait.
     *
     * @param traitId the local trait
     * @return its origin, or empty
     */
    default Optional<ForeignOrigin> traitOrigin(UUID traitId) {
        return Optional.empty();
    }

    /**
     * Every lent trait, in one read.
     *
     * @return the local ids of the traits that came from another domain
     */
    default Set<UUID> foreignTraitIds() {
        return Set.of();
    }

    /**
     * The local trait lent from an origin.
     *
     * @param origin where it came from
     * @return the local trait's id, or empty if none is here
     */
    default Optional<UUID> localTraitId(ForeignOrigin origin) {
        return Optional.empty();
    }

    /**
     * The lent traits that came from this source and are still in the schema (not removed).
     *
     * @param source the source
     * @return the traits' ids
     */
    default List<UUID> lentTraitsFrom(String source) {
        return List.of();
    }

    /**
     * Where a lent type's or trait's property came from: its id at the source, so a rename there is a rename here.
     * Empty for a local property, or one lent before properties carried their ids.
     *
     * @param propertyId the local property
     * @return its origin, or empty
     */
    default Optional<ForeignOrigin> propertyOrigin(UUID propertyId) {
        return Optional.empty();
    }

    /**
     * The local property standing for a property at the source.
     *
     * @param origin the property at the source
     * @return the local property's id, or empty if none is here
     */
    default Optional<UUID> localPropertyId(ForeignOrigin origin) {
        return Optional.empty();
    }

    /**
     * Where a received link came from: its id at the source. Empty for a local link.
     *
     * @param linkId the local link
     * @return its origin, or empty
     */
    default Optional<ForeignOrigin> linkOrigin(UUID linkId) {
        return Optional.empty();
    }

    /**
     * The local link standing for a link at the source.
     *
     * @param origin the link at the source
     * @return the local link's id, or empty if none is here
     */
    default Optional<UUID> localLinkId(ForeignOrigin origin) {
        return Optional.empty();
    }
}
