/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.ConditionGroup;
import org.ntrloc.graph.configuration.access.lang.Context;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.SignalBlock;
import org.ntrloc.graph.configuration.access.lang.StepToItem;
import org.ntrloc.graph.configuration.access.lang.StepToLink;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.StepToStateMachine;
import org.ntrloc.graph.configuration.access.lang.predicate.CountedPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.ntrloc.graph.configuration.access.lang.predicate.TotalityPredicate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A pipeline's watches, derived from its conditions: every property, link and state machine any condition's subject
 * names, each a reason to run it again.
 */
public final class WatchDerivation {

    /** Stands for "item created": the one trigger of a pipeline with no conditions at all, which watches no fact. */
    public static final UUID ITEM_CREATED = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private WatchDerivation() {
    }

    /**
     * The facts a pipeline watches: what it reads.
     *
     * @param pipeline the pipeline
     * @return the facts
     */
    public static Set<UUID> derive(Pipeline pipeline) {
        List<SignalBlock> blocks = pipeline.topLevelSignals();
        if (blocks.isEmpty()) {
            return Set.of(ITEM_CREATED);
        }
        Set<UUID> watchedIds = new HashSet<>();
        for (SignalBlock block : blocks) {
            switch (block) {
                case Condition c -> collectConditionWatches(c, null, watchedIds);
                // Each member condition inherits the group's own subject when it has none of its
                // own -- the same relationship SignalEvaluator resolves at evaluation time; watch
                // derivation has to follow the identical inheritance chain or it under-counts exactly
                // the facts a condition actually reads.
                case ConditionGroup g -> g.conditions().forEach(c -> collectConditionWatches(c, g.subject(), watchedIds));
            }
        }
        return watchedIds;
    }

    private static void collectConditionWatches(Condition condition, Context inherited, Set<UUID> ids) {
        Context subject = condition.subject() != null ? condition.subject() : inherited;
        collectPredicateWatches(condition.predicate(), subject, ids);
    }

    /**
     * Every effective subject in a predicate's tree, inherited where a predicate has none of its own; Self adds
     * nothing.
     */
    private static void collectPredicateWatches(Predicate predicate, Context inherited, Set<UUID> ids) {
        Context subject = predicate.subject() != null ? predicate.subject() : inherited;
        if (subject != null) {
            collectReferencedIds(subject, ids);
        }
        switch (predicate) {
            case TotalityPredicate t -> t.subPredicates().forEach(sub -> collectPredicateWatches(sub, subject, ids));
            case CountedPredicate c -> {
                collectPredicateWatches(c.subPredicate(), subject, ids);
                collectPredicateWatches(c.countPredicate(), subject, ids);
            }
            default -> {
                // A leaf value predicate nests nothing further.
            }
        }
    }

    private static void collectReferencedIds(Context context, Set<UUID> ids) {
        switch (context) {
            case StepToLink step -> {
                ids.add(step.linkPerspectiveId());
                collectReferencedIds(step.next(), ids);
            }
            case StepToItem step -> {
                ids.add(step.linkPerspectiveId());
                collectReferencedIds(step.next(), ids);
            }
            case StepToProperty step -> {
                ids.add(step.propertyId());
                collectReferencedIds(step.next(), ids);
            }
            case StepToStateMachine step -> ids.add(step.stateMachineId());
            // Self, or a chain with no terminal step: nothing to add, nothing to recurse into.
            case Self _ -> { /* nothing */ }
            case null -> { /* nothing */ }
        }
    }
}
