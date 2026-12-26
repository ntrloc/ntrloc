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
 */
public record Condition(UUID id, Context subject, Predicate predicate, @Nullable UUID otherwiseId) implements SignalBlock {

    public Condition {
        if (id == null) throw new IllegalArgumentException("Condition requires an id");
        if (predicate == null) throw new IllegalArgumentException("Condition requires exactly one predicate");
    }

    public Condition(UUID id, Context subject, Predicate predicate) {
        this(id, subject, predicate, null);
    }
}
