/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.StepToItem;
import org.ntrloc.graph.configuration.access.lang.StepToLink;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.StepToStateMachine;
import org.springframework.lang.Nullable;

/**
 * A sub-predicate evaluated for each instance its subject reaches, and a predicate on how many held: any, all and
 * thresholds alike. The subject is required. counts: count those that hold (PASSING, the default) or those that don't
 * (FAILING).
 */
public record CountedPredicate(Context subject, Predicate subPredicate, Predicate countPredicate, @Nullable Counts counts) implements Predicate {

    public enum Counts { PASSING, FAILING }

    public CountedPredicate(Context subject, Predicate subPredicate, Predicate countPredicate) {
        this(subject, subPredicate, countPredicate, null);
    }

    public boolean countsFailing() {
        return counts == Counts.FAILING;
    }

    public CountedPredicate {
        if (subject == null) throw new IllegalArgumentException("CountedPredicate requires a subject");
        if (subPredicate == null) throw new IllegalArgumentException("CountedPredicate requires exactly one sub-predicate");
        if (countPredicate == null) throw new IllegalArgumentException("CountedPredicate requires a count predicate");
        if (!containsEachStep(subject)) {
            throw new IllegalArgumentException("CountedPredicate's subject must include an `each` step somewhere in the chain");
        }
    }

    private static boolean containsEachStep(Context context) {
        return switch (context) {
            case StepToLink step -> step.each() || containsEachStep(step.next());
            case StepToItem step -> step.each() || containsEachStep(step.next());
            case StepToProperty step -> step.each() || containsEachStep(step.next());
            case Self _, StepToStateMachine _ -> false; // neither is steppable
            case null -> false;
        };
    }
}
