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
 * Where a single projected item (or one of its links) stands against its type's revisions (docs/ntrloc-schema-evolution-plan.md
 * steps 2.5, 4.6, 5.7, decision 11): its structural revision and the latest; for an item, each perspective the reader may
 * see on which its link count is behind (decision 23). What it lacks for each newer revision is in the read's edit
 * (ItemEdit.toMeet), as requirements: the gap and limit shapes here.
 */
public record ProjectedConformance(int revision, int latest,
                                   @JsonInclude(JsonInclude.Include.NON_EMPTY) List<PerspectiveStanding> perspectives) {

    /**
     * What one property lacks for a revision: `kind` (MISSING, WRONG_SHAPE, DUPLICATE, WRONG_TYPE, NOT_IN_LIST), the
     * property as that revision defines it, and for a list, which element (`index`).
     */
    public record Gap(String property, Kind kind, Requirement requires,
                      @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Integer index) {}

    public record Requirement(PropertyType type, PropertyCardinality cardinality, PropertyUsage usage) {}

    public record PerspectiveStanding(String perspective, int revision, int latest) {}

    /** max: null for any number. */
    public record Limits(int min, @Nullable Integer max) {}

    public enum Limit { MIN, MAX }

    public ProjectedConformance(int revision, int latest) {
        this(revision, latest, List.of());
    }

    public boolean behind() {
        return revision < latest;
    }
}
