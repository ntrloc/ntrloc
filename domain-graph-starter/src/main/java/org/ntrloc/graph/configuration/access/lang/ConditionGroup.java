/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Conditions sharing a subject, each with its own pin: a convenience, nothing N separate conditions couldn't do.
 * otherwiseId: a pin of the group's own, holding when none of its conditions does; null for none.
 *
 * @param subject what its conditions read
 * @param conditions the conditions
 * @param otherwiseId a pin holding exactly when it does not; null for none
 */
public record ConditionGroup(Context subject, List<Condition> conditions, @Nullable UUID otherwiseId) implements SignalBlock {

    /** Requires at least one condition: the editor starts every group with one. */
    public ConditionGroup {
        // One is a group still being built: the editor starts every group with one and adds more.
        if (conditions == null || conditions.isEmpty()) {
            throw new IllegalArgumentException("ConditionGroup requires at least 1 condition");
        }
        conditions = List.copyOf(conditions);
    }

    /**
     * A group with no otherwise pin.
     *
     * @param subject what its conditions read
     * @param conditions the conditions
     */
    public ConditionGroup(Context subject, List<Condition> conditions) {
        this(subject, conditions, null);
    }
}
