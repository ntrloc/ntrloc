/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Where a condition reads: Self (empty) is the pipeline's item; each step leads one hop on. A state machine step ends
 * the chain. each, on a to-many step, says whether it's iterated per instance or flattened.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = Self.class, name = "SELF"),
        @JsonSubTypes.Type(value = StepToLink.class, name = "STEP_TO_LINK"),
        @JsonSubTypes.Type(value = StepToItem.class, name = "STEP_TO_ITEM"),
        @JsonSubTypes.Type(value = StepToProperty.class, name = "STEP_TO_PROPERTY"),
        @JsonSubTypes.Type(value = StepToStateMachine.class, name = "STEP_TO_STATE_MACHINE")
})
public sealed interface Context
        permits Self, StepToLink, StepToItem, StepToProperty, StepToStateMachine {
}
