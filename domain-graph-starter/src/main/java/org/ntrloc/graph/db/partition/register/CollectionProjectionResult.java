package org.ntrloc.graph.db.partition.register;

import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** What RegisterQueryExecutor projects for an {@link ExplicitProjection}: committed items, keyed by id, with no names resolved. */
public record CollectionProjectionResult(List<ItemProjectionResult> items, @Nullable Counts counts,
                           Map<String, List<ValueCount>> termsFacetCounts, Map<String, List<ValueCount>> stateMachineFacetCounts) {

    public CollectionProjectionResult {
        items = List.copyOf(items);
        termsFacetCounts = Map.copyOf(termsFacetCounts);
        stateMachineFacetCounts = Map.copyOf(stateMachineFacetCounts);
    }

    /** Items matching the filter and access; and of those, items also matching every terms filter. */
    public record Counts(long total, long faceted) {}

    /**
     * How many items hold this value (null: no value). Terms facets come most-common first, then by value;
     * state machine facets in no particular order.
     */
    public record ValueCount(@Nullable String value, long count) {}

    /**
     * One committed item.
     *
     * @param properties          raw property values by property id (binary properties are not here; see binaryIdsByProperty)
     * @param currentStateIds     current state id by state machine id, for each machine the item is in
     * @param categoryIds           the categories the item carries
     * @param binaryIdsByProperty the binary attached under each binary property that has one
     * @param linksByPerspective  the selected, visible links from this item, by the perspective followed
     */
    public record ItemProjectionResult(UUID registerItemId, UUID itemId, UUID itemTypeId,
                          Map<UUID, Object> properties, Map<UUID, UUID> currentStateIds, Audit audit,
                          Set<UUID> categoryIds, Map<UUID, UUID> binaryIdsByProperty, Map<UUID, List<LinkProjectionResult>> linksByPerspective) {}

    /**
     * One committed link, as seen from its source item. standing: where it stands against its link type's revisions,
     * when the selection asked (LinkSelection.standings); null otherwise.
     */
    public record LinkProjectionResult(UUID linkId, UUID registerLinkId, UUID linkTypeId, UUID perspectiveId,
                          Map<UUID, Object> properties, Audit audit, ItemProjectionResult target, @Nullable LinkStanding standing) {}

    /** A link's revision of its link type, and the latest. */
    public record LinkStanding(int revision, int latest) {
        public boolean behind() {
            return revision < latest;
        }
    }

    public record Audit(OffsetDateTime createdDate, UUID createdBy,
                        @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedBy) {}
}
