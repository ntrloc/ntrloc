/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Turns facts into one boolean a block can act on, through exactly one predicate. subject: inherited when absent, Self
 * at the top level. id: its output pin, what gates name. otherwiseId: a second pin, holding exactly when it doesn't;
 * null for none.
 *
 * @param id its output pin
 * @param subject what it reads; inherited when absent
 * @param predicate its predicate
 * @param otherwiseId a pin holding exactly when it does not; null for none
 */
public record Condition(UUID id, Context subject, Predicate predicate, @Nullable UUID otherwiseId) implements SignalBlock {

    /** Requires an id and a predicate. */
    public Condition {
        if (id == null) throw new IllegalArgumentException("Condition requires an id");
        if (predicate == null) throw new IllegalArgumentException("Condition requires exactly one predicate");
    }

    /**
     * A condition with no otherwise pin.
     *
     * @param id its output pin
     * @param subject what it reads; inherited when absent
     * @param predicate its predicate
     */
    public Condition(UUID id, Context subject, Predicate predicate) {
        this(id, subject, predicate, null);
    }
}
