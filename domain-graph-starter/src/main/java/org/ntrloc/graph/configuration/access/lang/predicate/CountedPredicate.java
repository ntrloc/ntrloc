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

// Replaces CountedSignal -- wraps exactly one sub-predicate, evaluated repeatedly (once per instance
// of a to-many relationship via an `each` step somewhere in its own subject), and compares how many of
// those evaluations fired against how many ran, via an ordinary predicate (`count > 0`, `all matched`,
// etc.). This is how any/all/arbitrary-threshold quantification over a to-many link is expressed -- not
// as separate quantity kinds, just different thresholds on the same count. The wrapped sub-predicate
// can itself be a TotalityPredicate or another CountedPredicate, nested arbitrarily deep.
//
// Unlike every other predicate, `subject` here is required, not optional -- there's nothing sensible
// to inherit "repeat this per instance of ___" from if nothing names the to-many relationship at this
// level.
//
// `counts`: which instances are counted, those whose sub-predicate holds (PASSING, the default when null) or those
// whose doesn't (FAILING) -- "all of them" is no instance failing, `count = 0` over FAILING.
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
