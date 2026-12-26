/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.DisplayBinary;
import org.springframework.lang.Nullable;

/**
 * Looks up, live, the items behind proxies from one source: the seam a peering implementation fills. With none
 * installed, proxies are projected as they are held -- empty.
 */
public interface ProxyResolver {

    /**
     * What the source says of these items, keyed by their ids there. An item it doesn't answer for is left out.
     * links: perspectives to follow from each, at the source, along lent link types; one hop. Throws if the source
     * can't be asked at all (down, no longer related, not allowed to look up).
     *
     * @param source the source
     * @param originItemIds the items, by their ids at the source
     * @param links perspectives to follow from each, at the source
     * @return what the source says of them, by their ids there
     */
    Map<UUID, ResolvedItem> resolve(String source, Set<UUID> originItemIds, Set<String> links);

    /**
     * Items not held here, by their ids at the source, read on their own: an item of a referenced type, or one of a
     * placeholder type the source never sent. links: as resolve's, followed from each. The source answers only for
     * items the target may see. Throws as resolve does.
     *
     * @param source the source
     * @param originItemIds the items, by their ids at the source
     * @param links perspectives to follow from each, at the source
     * @return the items, by their ids there
     */
    Map<UUID, ReachedItem> reach(String source, Set<UUID> originItemIds, Set<String> links);

    /**
     * A collection projection over a type lent by this source (by its id there), run at the source: spec's filter,
     * sort, paging and properties, which may only name lent properties. displayBinary: whether each item's display
     * binary is asked for; if so, each comes with its item. No links followed. Throws as resolve does;
     * IllegalArgumentException, with the source's reason, if the source refuses the search as asked (a filter on a
     * property it doesn't lend, say).
     *
     * @param source the source
     * @param originTypeId the type, by its id at the source
     * @param spec the projection to run
     * @param displayBinary whether to ask for each item's display binary
     * @return what the search found
     */
    Found search(String source, UUID originTypeId, CollectionProjectionSpec spec, boolean displayBinary);

    /**
     * What a search found: one page of items, and how many there are in all.
     *
     * @param items the page of items
     * @param totalCount how many there are in all
     */
    record Found(List<ReachedItem> items, long totalCount) {
    }

    /**
     * An item as its source has it: property values by property name, its display label there, links followed, and its
     * display binary, if it has one, with a url through this domain.
     *
     * @param properties property values, by property name
     * @param displayLabel its display label at the source
     * @param links the links followed, by perspective
     * @param displayBinary its display binary, if it has one
     */
    record ResolvedItem(Map<String, Object> properties, String displayLabel, Map<String, List<ResolvedLink>> links,
                        @Nullable DisplayBinary displayBinary) {
        /** Treats unset links as none. */
        public ResolvedItem {
            links = links == null ? Map.of() : links;
        }

        /**
         * An item with no display binary.
         *
         * @param properties property values, by property name
         * @param displayLabel its display label at the source
         * @param links the links followed, by perspective
         */
        public ResolvedItem(Map<String, Object> properties, String displayLabel, Map<String, List<ResolvedLink>> links) {
            this(properties, displayLabel, links, null);
        }

        /**
         * An item with no links followed and no display binary.
         *
         * @param properties property values, by property name
         * @param displayLabel its display label at the source
         */
        public ResolvedItem(Map<String, Object> properties, String displayLabel) {
            this(properties, displayLabel, Map.of(), null);
        }
    }

    /**
     * A link followed at the source, and the item at its other end there.
     *
     * @param linkId the link's id at the source
     * @param item the item at its other end
     */
    record ResolvedLink(UUID linkId, ReachedItem item) {
    }

    /**
     * An item as the source has it, by its id there: its type's name here (a lent type), values, label, its display
     * binary, as ResolvedItem's, and links followed from it (reach only). The projection puts it in local
     * terms: as the proxy held here for it, if there is one, or else as a REACHED item.
     *
     * @param id the item's id at the source
     * @param itemType its type's name here
     * @param properties property values, by property name
     * @param displayLabel its display label at the source
     * @param displayBinary its display binary, if it has one
     * @param links the links followed from it, by perspective
     */
    record ReachedItem(UUID id, String itemType, Map<String, Object> properties, String displayLabel, @Nullable DisplayBinary displayBinary,
                       Map<String, List<ResolvedLink>> links) {
        /** Treats unset links as none. */
        public ReachedItem {
            links = links == null ? Map.of() : links;
        }

        /**
         * An item with no links followed.
         *
         * @param id the item's id at the source
         * @param itemType its type's name here
         * @param properties property values, by property name
         * @param displayLabel its display label at the source
         * @param displayBinary its display binary, if it has one
         */
        public ReachedItem(UUID id, String itemType, Map<String, Object> properties, String displayLabel, @Nullable DisplayBinary displayBinary) {
            this(id, itemType, properties, displayLabel, displayBinary, Map.of());
        }

        /**
         * An item with no links followed and no display binary.
         *
         * @param id the item's id at the source
         * @param itemType its type's name here
         * @param properties property values, by property name
         * @param displayLabel its display label at the source
         */
        public ReachedItem(UUID id, String itemType, Map<String, Object> properties, String displayLabel) {
            this(id, itemType, properties, displayLabel, null, Map.of());
        }
    }
}
