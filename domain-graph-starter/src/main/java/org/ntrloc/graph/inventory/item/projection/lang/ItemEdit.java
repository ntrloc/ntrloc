/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.ntrloc.graph.configuration.schema.list.AllowedControlledListValue;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedConformance.Gap;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedConformance.Limit;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedConformance.Limits;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * What may be edited on a single projected item: always part of a single-item read, never asked for. {@code revision}: the
 * item's own structural revision. {@code properties} and {@code groups}: each property the reader may read, as the item's own
 * revision defines it (or, for one its revision doesn't have, the first newer revision that does: {@code revision} says
 * which), and whether this reader may change it. {@code links}: per link name the reader may see, the limits at the item's
 * own cardinality revision, and whether they may add one. {@code binaryLinks}: per binary link the reader may see, what they
 * may do with it (BinaryLink). {@code toMeet}: per axis, one group per revision newer than the item's, each listing only what
 * the item lacks for it.
 *
 * @param revision the item's own structural revision
 * @param properties the properties the reader may read, and whether they may change each
 * @param groups the property groups, likewise
 * @param links per link name the reader may see: its limits, and whether they may add one
 * @param binaryLinks per binary link the reader may see: what they may do with it
 * @param delete whether they may delete the item
 * @param toMeet per axis, one group per newer revision, listing what the item lacks for it
 */
public record ItemEdit(int revision, List<Property> properties, List<Group> groups, Map<String, Link> links,
                       Map<String, BinaryLink> binaryLinks, boolean delete, List<ToMeet> toMeet) {

    /**
     * What the reader may do with one of the item's binary links: attach binaries through it, detach them, and change
     * which of its link properties (by dot path).
     *
     * @param attach whether they may attach binaries through it
     * @param detach whether they may detach them
     * @param properties the link properties they may change, by dot path
     */
    public record BinaryLink(boolean attach, boolean detach, List<String> properties) {}

    /**
     * One property as the item's revision defines it, and whether the reader may change it.
     *
     * @param name its name
     * @param type its type
     * @param cardinality its cardinality
     * @param usage its usage
     * @param revision the revision whose definition this is
     * @param values a controlled list's values
     * @param editable whether the reader may change it
     */
    public record Property(String name, PropertyType type, PropertyCardinality cardinality, PropertyUsage usage, int revision,
                           @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable List<AllowedControlledListValue> values, boolean editable) {}

    /**
     * A property group, with its properties and groups.
     *
     * @param name its name
     * @param properties its properties
     * @param groups its groups
     */
    public record Group(String name, List<Property> properties, List<Group> groups) {}

    /**
     * A link list's limits at the item's own cardinality revision on it.
     *
     * @param revision that revision
     * @param min the minimum
     * @param max the maximum; null for any number
     * @param add whether the reader may add a link
     */
    public record Link(int revision, int min, @Nullable Integer max, boolean add) {}

    /**
     * One newer revision on one axis, and what the item (or link) lacks for it. STRUCTURE and LINK_TYPE carry {@code gaps}, and
     * {@code defines}: each readable property whose definition there differs from the edit's (its own revision's), as that
     * revision defines it, named by its dot path -- what an edit towards that revision takes. LINK_COUNT carries the
     * perspective, its limits and which one isn't met (null: none).
     *
     * @param axis which axis
     * @param perspective for LINK_COUNT: the perspective
     * @param revision the newer revision
     * @param gaps for STRUCTURE and LINK_TYPE: what the item or link lacks
     * @param defines for STRUCTURE and LINK_TYPE: each readable property whose definition there differs
     * @param requires for LINK_COUNT: the limits
     * @param unmet for LINK_COUNT: which limit isn't met; null for none
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ToMeet(Axis axis, @Nullable String perspective, int revision, @Nullable List<Gap> gaps, @Nullable List<Property> defines,
                         @Nullable Limits requires, @Nullable Limit unmet) {

        /**
         * What an item or link lacks for a newer structure or link type revision.
         *
         * @param axis STRUCTURE or LINK_TYPE
         * @param revision the newer revision
         * @param gaps what it lacks
         * @param defines the properties whose definitions there differ
         * @return the group
         */
        public static ToMeet structure(Axis axis, int revision, List<Gap> gaps, List<Property> defines) {
            return new ToMeet(axis, null, revision, gaps, defines, null, null);
        }

        /**
         * What an item's link count lacks for a newer cardinality revision.
         *
         * @param perspective the perspective
         * @param revision the newer revision
         * @param requires its limits
         * @param unmet which limit isn't met; null for none
         * @return the group
         */
        public static ToMeet linkCount(String perspective, int revision, Limits requires, @Nullable Limit unmet) {
            return new ToMeet(Axis.LINK_COUNT, perspective, revision, null, null, requires, unmet);
        }
    }

    /** What a newer revision is of. */
    public enum Axis {
        /** The item's structural revision: its properties. */
        STRUCTURE,

        /** A perspective's cardinality revision: how many links it takes. */
        LINK_COUNT,

        /** A link's own link type revision: its link properties. */
        LINK_TYPE
    }

    /**
     * A link's own: its link properties at its own revision, whether the reader may remove it, and its LINK_TYPE groups.
     *
     * @param revision the link's own revision
     * @param properties its link properties
     * @param groups its link property groups
     * @param remove whether the reader may remove it
     * @param toMeet its LINK_TYPE groups
     */
    public record LinkEdit(int revision, List<Property> properties, List<Group> groups, boolean remove, List<ToMeet> toMeet) {}
}
