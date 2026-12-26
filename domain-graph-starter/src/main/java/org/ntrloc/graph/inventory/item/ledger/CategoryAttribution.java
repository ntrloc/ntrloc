/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.UUID;

/**
 * Where a category change came from: a person (ManuallyAppliedCategory) or the category pipeline
 * (PipelineAppliedCategory), each with its own required fields.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "source")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ManuallyAppliedCategory.class, name = "MANUAL"),
        @JsonSubTypes.Type(value = PipelineAppliedCategory.class, name = "PIPELINE")
})
public sealed interface CategoryAttribution permits ManuallyAppliedCategory, PipelineAppliedCategory {
    /**
     * The category applied or removed.
     *
     * @return the category's id
     */
    UUID categoryId();
}
