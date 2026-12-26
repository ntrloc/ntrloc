/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** A condition or condition group: evaluated only when something needs its value, never fed anything. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = Condition.class, name = "CONDITION"),
        @JsonSubTypes.Type(value = ConditionGroup.class, name = "CONDITION_GROUP")
})
public sealed interface SignalBlock permits Condition, ConditionGroup {
}
