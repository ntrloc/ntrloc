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
 * What may be edited on a single projected item (docs/ntrloc-schema-evolution-plan.md step 5.7, decisions 36-38, 40):
 * always part of a single-item read, never asked for. `revision`: the item's own structural revision. `properties` and
 * `groups`: each property the reader may read, as the item's own revision defines it (or, for one its revision doesn't
 * have, the first newer revision that does: `revision` says which), and whether this reader may change it. `links`: per
 * link name the reader may see, the limits at the item's own cardinality revision, and whether they may add one.
 * `binaryLinks`: per binary link the reader may see, what they may do with it (BinaryLink).
 * `toMeet`: per axis, one group per revision newer than the item's, each listing only what the item lacks for it.
 */
public record ItemEdit(int revision, List<Property> properties, List<Group> groups, Map<String, Link> links,
                       Map<String, BinaryLink> binaryLinks, boolean delete, List<ToMeet> toMeet) {

    /**
     * What the reader may do with one of the item's binary links: attach binaries through it, detach them, and change
     * which of its link properties (by dot path).
     */
    public record BinaryLink(boolean attach, boolean detach, List<String> properties) {}

    /** values: a controlled list's. */
    public record Property(String name, PropertyType type, PropertyCardinality cardinality, PropertyUsage usage, int revision,
                           @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable List<AllowedControlledListValue> values, boolean editable) {}

    public record Group(String name, List<Property> properties, List<Group> groups) {}

    /** revision: the item's own cardinality revision on it; max null for any number. */
    public record Link(int revision, int min, @Nullable Integer max, boolean add) {}

    /**
     * One newer revision on one axis, and what the item (or link) lacks for it. STRUCTURE and LINK_TYPE carry `gaps`, and
     * `defines`: each readable property whose definition there differs from the edit's (its own revision's), as that
     * revision defines it, named by its dot path -- what an edit towards that revision takes. LINK_COUNT carries the
     * perspective, its limits and which one isn't met (null: none).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ToMeet(Axis axis, @Nullable String perspective, int revision, @Nullable List<Gap> gaps, @Nullable List<Property> defines,
                         @Nullable Limits requires, @Nullable Limit unmet) {

        public static ToMeet structure(Axis axis, int revision, List<Gap> gaps, List<Property> defines) {
            return new ToMeet(axis, null, revision, gaps, defines, null, null);
        }

        public static ToMeet linkCount(String perspective, int revision, Limits requires, @Nullable Limit unmet) {
            return new ToMeet(Axis.LINK_COUNT, perspective, revision, null, null, requires, unmet);
        }
    }

    public enum Axis { STRUCTURE, LINK_COUNT, LINK_TYPE }

    /** A link's own: its link properties at its own revision, whether the reader may remove it, and its LINK_TYPE groups. */
    public record LinkEdit(int revision, List<Property> properties, List<Group> groups, boolean remove, List<ToMeet> toMeet) {}
}
