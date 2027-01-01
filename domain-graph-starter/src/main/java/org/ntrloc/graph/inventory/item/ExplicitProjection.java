/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.ntrloc.graph.sql.Comparison;
import org.ntrloc.graph.sql.Page;
import org.ntrloc.graph.sql.ValueType;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A projection already resolved against the schema: every name is an id, every permission is a plain
 * category condition, and every request error has already been raised. RegisterStore compiles it to SQL
 * against its own tables and trusts it as given.
 *
 * @param itemTypeIds        the item types whose rows are read (exactly one, until cross-type queries move here)
 * @param filter             which rows match
 * @param access             which rows the caller may see at all
 * @param termsFilters       facet selections; each narrows the rows, and every terms facet but its own property's
 * @param termsFacets        value counts per property, over the filtered rows
 * @param stateMachineFacets item counts per current state, over the filtered rows (terms filters don't apply)
 * @param sort               row order
 * @param page               which rows to return, or null for all
 * @param links              which links to return with each row, nested as deep as requested
 * @param linkAccess         which of those links the caller may see
 * @param count              whether to count the filtered rows; when it does and none match, no rows are read
 * @param categories         where items' categories come from, for access and for each row's categories
 * @param withhold           whether to leave out items withheld from users (WithheldItems): yes for a search; not for
 *                           an item read by its id
 * @param counts             per row, how many links of each of these it has (a Link's condition, counted rather than
 *                           tested), in this order: what Sort can order by (SortKey.Count) and each row comes back with
 */
public record ExplicitProjection(Set<UUID> itemTypeIds, Condition filter, Access access,
                                 List<TermsFilter> termsFilters, List<TermsFacet> termsFacets, List<StateMachineFacet> stateMachineFacets,
                                 Sort sort, @Nullable Page page, LinkSelection links, LinkAccess linkAccess, boolean count,
                                 CategorySource categories, boolean withhold, List<Condition.Link> counts) {

    /** Copies the lists; needs at least one item type. */
    public ExplicitProjection {
        itemTypeIds = Set.copyOf(itemTypeIds);
        if (itemTypeIds.isEmpty()) throw new IllegalArgumentException("An ExplicitProjection needs at least one item type");
        termsFilters = List.copyOf(termsFilters);
        termsFacets = List.copyOf(termsFacets);
        stateMachineFacets = List.copyOf(stateMachineFacets);
        counts = List.copyOf(counts);
    }

    /**
     * Without counts.
     *
     * @param itemTypeIds the item types whose rows are read
     * @param filter which rows match
     * @param access which rows the caller may see
     * @param termsFilters facet selections
     * @param termsFacets value counts per property
     * @param stateMachineFacets item counts per current state
     * @param sort row order
     * @param page which rows to return, or null for all
     * @param links which links to return with each row
     * @param linkAccess which of those links the caller may see
     * @param count whether to count the filtered rows
     * @param categories where items' categories come from
     * @param withhold whether to leave out items withheld from users
     */
    public ExplicitProjection(Set<UUID> itemTypeIds, Condition filter, Access access,
                              List<TermsFilter> termsFilters, List<TermsFacet> termsFacets, List<StateMachineFacet> stateMachineFacets,
                              Sort sort, @Nullable Page page, LinkSelection links, LinkAccess linkAccess, boolean count,
                              CategorySource categories, boolean withhold) {
        this(itemTypeIds, filter, access, termsFilters, termsFacets, stateMachineFacets, sort, page, links, linkAccess, count, categories, withhold,
                List.of());
    }

    /**
     * Reading live's categories.
     *
     * @param itemTypeIds the item types whose rows are read
     * @param filter which rows match
     * @param access which rows the caller may see
     * @param termsFilters facet selections
     * @param termsFacets value counts per property
     * @param stateMachineFacets item counts per current state
     * @param sort row order
     * @param page which rows to return, or null for all
     * @param links which links to return with each row
     * @param linkAccess which of those links the caller may see
     * @param count whether to count the filtered rows
     */
    public ExplicitProjection(Set<UUID> itemTypeIds, Condition filter, Access access,
                              List<TermsFilter> termsFilters, List<TermsFacet> termsFacets, List<StateMachineFacet> stateMachineFacets,
                              Sort sort, @Nullable Page page, LinkSelection links, LinkAccess linkAccess, boolean count) {
        this(itemTypeIds, filter, access, termsFilters, termsFacets, stateMachineFacets, sort, page, links, linkAccess, count,
                CategorySource.Live.INSTANCE, true);
    }

    /**
     * A search, with the categories from where it says, leaving out what's withheld.
     *
     * @param itemTypeIds the item types whose rows are read
     * @param filter which rows match
     * @param access which rows the caller may see
     * @param termsFilters facet selections
     * @param termsFacets value counts per property
     * @param stateMachineFacets item counts per current state
     * @param sort row order
     * @param page which rows to return, or null for all
     * @param links which links to return with each row
     * @param linkAccess which of those links the caller may see
     * @param count whether to count the filtered rows
     * @param categories where items' categories come from
     */
    public ExplicitProjection(Set<UUID> itemTypeIds, Condition filter, Access access,
                              List<TermsFilter> termsFilters, List<TermsFacet> termsFacets, List<StateMachineFacet> stateMachineFacets,
                              Sort sort, @Nullable Page page, LinkSelection links, LinkAccess linkAccess, boolean count,
                              CategorySource categories) {
        this(itemTypeIds, filter, access, termsFilters, termsFacets, stateMachineFacets, sort, page, links, linkAccess, count, categories, true);
    }

    /**
     * One item, by its business id, with no access condition on the item itself (the caller has already checked it).
     *
     * @param itemTypeId the item's type
     * @param itemId the item
     * @param links which links to return with it
     * @param linkAccess which of those the caller may see
     * @param categories where its categories come from
     * @return the projection
     */
    public static ExplicitProjection singleItem(UUID itemTypeId, UUID itemId, LinkSelection links, LinkAccess linkAccess,
                                                CategorySource categories) {
        return new ExplicitProjection(Set.of(itemTypeId), new Condition.ItemIdIs(itemId), Access.Unrestricted.INSTANCE,
                List.of(), List.of(), List.of(), Sort.DEFAULT, null, links, linkAccess, false, categories, false);
    }

    /**
     * Which links to follow from a row: through these perspectives (null: every perspective), and from each link's
     * target, the nested selection keyed by the perspective it was reached through (none when absent). standings: also
     * read where each link at this level stands against its link type's revisions, for a single-item projection's own
     * links.
     *
     * @param perspectiveIds the perspectives to follow; null for every one
     * @param nested what to follow from each link's target, by the perspective it was reached through
     * @param standings whether to read where each link at this level stands
     */
    public record LinkSelection(@Nullable Set<UUID> perspectiveIds, Map<UUID, LinkSelection> nested, boolean standings) {
        public static final LinkSelection NONE = new LinkSelection(Set.of(), Map.of());
        public static final LinkSelection ALL_DIRECT = new LinkSelection(null, Map.of());

        /** Copies the set and map. */
        public LinkSelection {
            perspectiveIds = perspectiveIds == null ? null : Set.copyOf(perspectiveIds);
            nested = Map.copyOf(nested);
        }

        /**
         * A selection without standings.
         *
         * @param perspectiveIds the perspectives to follow; null for every one
         * @param nested what to follow from each link's target
         */
        public LinkSelection(@Nullable Set<UUID> perspectiveIds, Map<UUID, LinkSelection> nested) {
            this(perspectiveIds, nested, false);
        }

        /**
         * The same selection, with standings.
         *
         * @return the selection
         */
        public LinkSelection withStandings() {
            return new LinkSelection(perspectiveIds, nested, true);
        }

        /**
         * Whether it follows no links at all.
         *
         * @return whether it does
         */
        public boolean isNone() {
            return perspectiveIds != null && perspectiveIds.isEmpty();
        }
    }

    /**
     * Which links the caller may see. All three conditions must hold: the link's source item carries a
     * category granting read on the perspective followed; the target's item type is readable; and the
     * target carries a category granting item read. Links failing any are left out, as if absent.
     */
    public sealed interface LinkAccess {
        /** Every link may be followed. */
        enum Unrestricted implements LinkAccess {
            /** The one instance. */
            INSTANCE
        }

        /**
         * Links the caller's categories and readable types grant.
         *
         * @param readablePerspectiveIdsBySourceCategory for each category, the perspectives it grants reading through
         * @param readableTargetItemTypeIds the item types the caller may read
         * @param targetItemReadCategoryIds the categories granting item read
         */
        record Granted(Map<UUID, Set<UUID>> readablePerspectiveIdsBySourceCategory, Set<UUID> readableTargetItemTypeIds,
                       Set<UUID> targetItemReadCategoryIds) implements LinkAccess {
            /** Copies the sets and map. */
            public Granted {
                readablePerspectiveIdsBySourceCategory = Map.copyOf(readablePerspectiveIdsBySourceCategory);
                readableTargetItemTypeIds = Set.copyOf(readableTargetItemTypeIds);
                targetItemReadCategoryIds = Set.copyOf(targetItemReadCategoryIds);
            }
        }
    }

    /**
     * Items whose stored value for the property is one of {@code values}, or absent when {@code includeNull}. Matches everything when both are empty/false.
     *
     * @param propertyId the property
     * @param values the values
     * @param includeNull whether items with no value match
     */
    public record TermsFilter(UUID propertyId, List<String> values, boolean includeNull) {
        /** Copies the values. */
        public TermsFilter { values = List.copyOf(values); }
    }

    /**
     * A terms facet: value counts for a property.
     *
     * @param key the facet's key in the result
     * @param propertyId the property
     */
    public record TermsFacet(String key, UUID propertyId) {}

    /**
     * A state machine facet: item counts per current state.
     *
     * @param key the facet's key in the result
     * @param stateMachineId the state machine
     */
    public record StateMachineFacet(String key, UUID stateMachineId) {}

    /** Which rows match. */
    public sealed interface Condition {
        /** Every row. */
        enum All implements Condition {
            /** The one instance. */
            INSTANCE
        }

        /**
         * The item with this business id.
         *
         * @param itemId the item
         */
        record ItemIdIs(UUID itemId) implements Condition {}

        /**
         * Every condition holds.
         *
         * @param conditions the conditions
         */
        record And(List<Condition> conditions) implements Condition {
            /** Copies the conditions. */
            public And { conditions = List.copyOf(conditions); }
        }

        /**
         * Any condition holds.
         *
         * @param conditions the conditions
         */
        record Or(List<Condition> conditions) implements Condition {
            /** Copies the conditions. */
            public Or { conditions = List.copyOf(conditions); }
        }

        /**
         * The condition doesn't hold.
         *
         * @param condition the condition
         */
        record Not(Condition condition) implements Condition {}

        /**
         * The item has a stored value for this property.
         *
         * @param propertyId the property
         */
        record PropertyExists(UUID propertyId) implements Condition {}

        /**
         * The property's stored value compared with {@code value}, both as {@code type} (so 30.0 equals 30, and 9 is less
         * than 10). {@code mayHoldList}: some item may hold it as a list; then a list matches when any element does (not
         * equals: when none equals).
         *
         * @param propertyId the property
         * @param comparison how they're compared
         * @param value the value, as text
         * @param type the type both are compared as
         * @param mayHoldList whether some item may hold it as a list
         */
        record PropertyCompare(UUID propertyId, Comparison comparison, String value, ValueType type, boolean mayHoldList) implements Condition {}

        /**
         * The item is currently in this state of this state machine.
         *
         * @param stateMachineId the state machine
         * @param stateId the state
         */
        record InState(UUID stateMachineId, UUID stateId) implements Condition {}

        /**
         * The item has a visible link through the perspective (of the link type) that passes the condition, whose subject
         * is the link: property conditions test the link's own properties, and LinkedItem its far end. Visible as the
         * projection's LinkAccess says, the far item committed and not withheld.
         *
         * @param perspectiveId the perspective, on the item's side
         * @param linkTypeId its link type, whose table holds the link's properties
         * @param condition what the link must pass
         */
        record Link(UUID perspectiveId, UUID linkTypeId, Condition condition) implements Condition {}

        /**
         * Inside a Link: the item at its far end passes the condition for its type (each type resolved on its own, its
         * own table); a far item of a type not given doesn't pass.
         *
         * @param byItemType the condition, by the far item's type
         */
        record LinkedItem(Map<UUID, Condition> byItemType) implements Condition {
            /** Copies the map. */
            public LinkedItem { byItemType = Map.copyOf(byItemType); }
        }
    }

    /**
     * Rows in order of each key in turn (each nulls last), ties left by all of them broken by item id.
     *
     * @param orders the keys, first first
     */
    public record Sort(List<Order> orders) {
        /** By item id. */
        public static final Sort DEFAULT = new Sort(SortKey.Column.ITEM_ID, false);

        /** Copies the keys. */
        public Sort { orders = List.copyOf(orders); }

        /**
         * By one key.
         *
         * @param key what to sort by
         * @param descending whether in descending order
         */
        public Sort(SortKey key, boolean descending) {
            this(List.of(new Order(key, descending)));
        }

        /**
         * One key of an order.
         *
         * @param key what to sort by
         * @param descending whether in descending order
         */
        public record Order(SortKey key, boolean descending) {}
    }

    /** What rows are sorted by. */
    public sealed interface SortKey {
        /** A column to sort by. */
        enum Column implements SortKey {
            /** The item's id. */
            ITEM_ID,

            /** When it was created. */
            CREATED_DATE,

            /** Who created it. */
            CREATED_BY,

            /** When it was last updated. */
            UPDATED_DATE,

            /** Who last updated it. */
            UPDATED_BY,

            /** Its visibility state. */
            VISIBILITY_STATE
        }

        /**
         * By item type name; the names are supplied, since the register doesn't hold them.
         *
         * @param namesByItemTypeId the names, by item type id
         */
        record ItemTypeName(Map<UUID, String> namesByItemTypeId) implements SortKey {
            /** Copies the names. */
            public ItemTypeName { namesByItemTypeId = Map.copyOf(namesByItemTypeId); }
        }

        /**
         * By a stored property value, compared as {@code type}.
         *
         * @param propertyId the property
         * @param type what it's compared as
         */
        record Property(UUID propertyId, ValueType type) implements SortKey {}

        /**
         * By one of the projection's counts.
         *
         * @param index which, in the projection's counts
         */
        record Count(int index) implements SortKey {}
    }


    /** Which rows the caller may see at all. */
    public sealed interface Access {
        /** No access condition: an admin, or a caller whose access was checked some other way. */
        enum Unrestricted implements Access {
            /** The one instance. */
            INSTANCE
        }

        /**
         * Only items carrying at least one of these categories. None means nothing is visible.
         *
         * @param categoryIds the categories
         */
        record AnyCategory(Set<UUID> categoryIds) implements Access {
            /** Copies the categories. */
            public AnyCategory { categoryIds = Set.copyOf(categoryIds); }
        }
    }
}
