/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.springframework.lang.Nullable;

import java.util.UUID;

// Replaces Signal. A condition is the pipeline's only mechanism for turning a fact, or combination of
// facts, into a single boolean a decision step can act on -- see the category decision pipeline design
// notes, "Conditions: reading facts". Always wraps exactly one predicate; its own output is a pure
// passthrough of that predicate's result, never a separate computation.
//
// `subject` is nullable -- DRY-only; inherited from whatever contains this condition when absent. A
// top-level condition with no subject of its own resolves against Self (the item the pipeline belongs
// to), the same root default signals always had.
//
// `id` is this condition's own output pin's identity -- what a carrier block's `gate` field (a UUID)
// resolves against, whether this condition sits standalone at the pipeline's top level or nested inside
// a ConditionGroup.
//
// `otherwiseId`, when set, is a second output pin: it holds exactly when the condition doesn't (an item with nothing
// to read included). Null: no such pin.
public record Condition(UUID id, Context subject, Predicate predicate, @Nullable UUID otherwiseId) implements SignalBlock {

    public Condition {
        if (id == null) throw new IllegalArgumentException("Condition requires an id");
        if (predicate == null) throw new IllegalArgumentException("Condition requires exactly one predicate");
    }

    public Condition(UUID id, Context subject, Predicate predicate) {
        this(id, subject, predicate, null);
    }
}
