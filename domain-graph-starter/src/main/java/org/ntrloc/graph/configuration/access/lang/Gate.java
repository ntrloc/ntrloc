/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.List;
import java.util.UUID;

/**
 * Whether a carrier block fires: its condition pins combined by quantity. No pins means it always fires, whatever the
 * quantity.
 *
 * @param conditionOutputPinIds the condition pins
 * @param quantity how many must hold
 */
public record Gate(List<UUID> conditionOutputPinIds, Quantity quantity) {

    public static final Gate UNCONDITIONAL = new Gate(List.of(), Quantity.ALL);

    /** No pins means none; no quantity means all. */
    public Gate {
        conditionOutputPinIds = conditionOutputPinIds == null ? List.of() : List.copyOf(conditionOutputPinIds);
        quantity = quantity == null ? Quantity.ALL : quantity;
    }

    /**
     * A gate on one condition pin.
     *
     * @param conditionOutputPinId the pin
     * @return the gate
     */
    public static Gate of(UUID conditionOutputPinId) {
        return new Gate(List.of(conditionOutputPinId), Quantity.ALL);
    }

    /**
     * Whether it always fires: it has no pins.
     *
     * @return whether it does
     */
    public boolean isUnconditional() {
        return conditionOutputPinIds.isEmpty();
    }
}
