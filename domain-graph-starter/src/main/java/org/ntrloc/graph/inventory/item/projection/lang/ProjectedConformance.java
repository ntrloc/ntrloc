/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.ntrloc.graph.configuration.schema.revision.StructuralDefinitions.Kind;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.lang.Nullable;

import java.util.List;

/**
 * Where a single projected item (or one of its links) stands against its type's revisions. What it lacks for each newer
 * revision is in the read's edit (ItemEdit.toMeet), as requirements: the gap and limit shapes here.
 *
 * @param revision its structural revision
 * @param latest the latest
 * @param perspectives for an item: each perspective the reader may see on which its link count is behind
 */
public record ProjectedConformance(int revision, int latest,
                                   @JsonInclude(JsonInclude.Include.NON_EMPTY) List<PerspectiveStanding> perspectives) {

    /**
     * What one property lacks for a revision: {@code kind} (MISSING, WRONG_SHAPE, DUPLICATE, WRONG_TYPE, NOT_IN_LIST), the
     * property as that revision defines it, and for a list, which element ({@code index}).
     *
     * @param property the property, by dot path
     * @param kind what kind of gap
     * @param requires the property as that revision defines it
     * @param index for a list: which element
     */
    public record Gap(String property, Kind kind, Requirement requires,
                      @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Integer index) {}

    /**
     * A property as a revision defines it.
     *
     * @param type its type
     * @param cardinality its cardinality
     * @param usage its usage
     */
    public record Requirement(PropertyType type, PropertyCardinality cardinality, PropertyUsage usage) {}

    /**
     * Where an item stands on one perspective's link counts.
     *
     * @param perspective the perspective
     * @param revision its cardinality revision
     * @param latest the latest
     */
    public record PerspectiveStanding(String perspective, int revision, int latest) {}

    /**
     * max: null for any number.
     *
     * @param min the minimum
     * @param max the maximum; null for any number
     */
    public record Limits(int min, @Nullable Integer max) {}

    /** Which limit. */
    public enum Limit {
        /** The minimum. */
        MIN,

        /** The maximum. */
        MAX
    }

    /**
     * A standing with no perspectives behind.
     *
     * @param revision its structural revision
     * @param latest the latest
     */
    public ProjectedConformance(int revision, int latest) {
        this(revision, latest, List.of());
    }

    /**
     * Whether it's behind the latest revision.
     *
     * @return whether it is
     */
    public boolean behind() {
        return revision < latest;
    }
}
