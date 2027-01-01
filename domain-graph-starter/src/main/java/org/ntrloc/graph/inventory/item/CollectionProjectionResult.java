/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What RegisterQueryExecutor projects for an {@link ExplicitProjection}: committed items, keyed by id, with no names resolved.
 *
 * @param items the items
 * @param counts how many match, when counted
 * @param termsFacetCounts value counts, by facet key
 * @param stateMachineFacetCounts state counts, by facet key
 * @param linkCounts each item's link counts (ExplicitProjection#counts, in that order), by its register row
 */
public record CollectionProjectionResult(List<ItemProjectionResult> items, @Nullable Counts counts,
                           Map<String, List<ValueCount>> termsFacetCounts, Map<String, List<ValueCount>> stateMachineFacetCounts,
                           Map<UUID, List<Long>> linkCounts) {

    /** Copies the lists and maps. */
    public CollectionProjectionResult {
        items = List.copyOf(items);
        termsFacetCounts = Map.copyOf(termsFacetCounts);
        stateMachineFacetCounts = Map.copyOf(stateMachineFacetCounts);
        linkCounts = Map.copyOf(linkCounts);
    }

    /**
     * Items matching the filter and access; and of those, items also matching every terms filter.
     *
     * @param total items matching the filter and access
     * @param faceted those also matching every terms filter
     */
    public record Counts(long total, long faceted) {}

    /**
     * How many items hold this value (null: no value). Terms facets come most-common first, then by value;
     * state machine facets in no particular order.
     *
     * @param value the value; null for none
     * @param count how many items hold it
     */
    public record ValueCount(@Nullable String value, long count) {}

    /**
     * One committed item.
     *
     * @param properties          raw property values by property id
     * @param currentStateIds     current state id by state machine id, for each machine the item is in
     * @param categoryIds           the categories the item carries
     * @param linksByPerspective  the selected, visible links from this item, by the perspective followed
     * @param registerItemId the item's register row
     * @param itemId the item
     * @param itemTypeId its type
     * @param audit who made and changed it, and when
     */
    public record ItemProjectionResult(UUID registerItemId, UUID itemId, UUID itemTypeId,
                          Map<UUID, Object> properties, Map<UUID, UUID> currentStateIds, Audit audit,
                          Set<UUID> categoryIds, Map<UUID, List<LinkProjectionResult>> linksByPerspective) {}

    /**
     * One committed link, as seen from its source item. standing: where it stands against its link type's revisions,
     * when the selection asked (LinkSelection.standings); null otherwise.
     *
     * @param linkId the link
     * @param registerLinkId its register row
     * @param linkTypeId its type
     * @param perspectiveId the perspective followed
     * @param properties its property values, by property id
     * @param audit who made and changed it, and when
     * @param target the item at its other end
     * @param standing where it stands, when asked
     */
    public record LinkProjectionResult(UUID linkId, UUID registerLinkId, UUID linkTypeId, UUID perspectiveId,
                          Map<UUID, Object> properties, Audit audit, ItemProjectionResult target, @Nullable LinkStanding standing) {}

    /**
     * A link's revision of its link type, and the latest.
     *
     * @param revision the link's revision
     * @param latest the latest revision
     */
    public record LinkStanding(int revision, int latest) {
        /**
         * Whether the link is behind the latest revision.
         *
         * @return whether it is
         */
        public boolean behind() {
            return revision < latest;
        }
    }

    /**
     * Who made a record and last changed it, and when.
     *
     * @param createdDate when it was made
     * @param createdBy who made it
     * @param updatedDate when it was last changed
     * @param updatedBy who last changed it
     */
    public record Audit(OffsetDateTime createdDate, UUID createdBy,
                        @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedBy) {}
}
