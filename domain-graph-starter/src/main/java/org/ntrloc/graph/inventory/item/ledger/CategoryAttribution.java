/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.UUID;

// A category change always comes from exactly one source -- a person acting directly
// (ManuallyAppliedCategory) or the category decision pipeline (PipelineAppliedCategory) -- never more
// than one at a time in a given ledger entry. Modeling this as a sealed interface with per-source
// variants, rather than one record with optional fields, makes each source's required fields
// actually required.
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "source")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ManuallyAppliedCategory.class, name = "MANUAL"),
        @JsonSubTypes.Type(value = PipelineAppliedCategory.class, name = "PIPELINE")
})
public sealed interface CategoryAttribution permits ManuallyAppliedCategory, PipelineAppliedCategory {
    UUID categoryId();
}
