/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * An item's standing in one state machine. Active: currentState, and the transitions the caller may execute from it.
 * Inactive: whether the caller may start it; an ended machine looks the same as one never started.
 */
public record ProjectedItemState(
        @Nullable String currentState,
        @Nullable String currentTransition,
        boolean startable,
        List<AvailableTransition> availableTransitions) {}
