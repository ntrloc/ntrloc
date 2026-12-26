/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import org.ntrloc.graph.configuration.access.lang.predicate.CountedPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.ntrloc.graph.configuration.access.lang.predicate.TotalityPredicate;
import org.springframework.lang.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What a pipeline reads, as paths from the item it categorizes: the link perspectives stepped through, in order, and
 * what's read at the end -- a property, a state machine's state, or (null) the linked items themselves. Subjects
 * resolve as SignalEvaluator resolves them: a predicate's own subject replaces the one it would inherit, and a counting
 * condition's sub-test with a subject of its own starts from each item it counts.
 */
public final class ReadPaths {

    /**
     * One thing a pipeline reads, as a path from the categorized item.
     *
     * @param perspectives stepped through from the categorized item, in order
     * @param fact what's read at the end, or null
     * @param onLink whether the fact is a property of the link the last perspective steps onto
     */
    public record ReadPath(List<UUID> perspectives, @Nullable UUID fact, boolean onLink) {
        /** Copies the perspectives. */
        public ReadPath {
            perspectives = List.copyOf(perspectives);
        }

        /**
         * A path whose fact is on an item.
         *
         * @param perspectives stepped through from the categorized item, in order
         * @param fact what's read at the end, or null
         */
        public ReadPath(List<UUID> perspectives, @Nullable UUID fact) {
            this(perspectives, fact, false);
        }
    }

    private ReadPaths() {
    }

    /**
     * Every path the pipeline reads.
     *
     * @param pipeline the pipeline
     * @return the paths
     */
    public static Set<ReadPath> derive(Pipeline pipeline) {
        Set<ReadPath> paths = new LinkedHashSet<>();
        for (SignalBlock block : pipeline.topLevelSignals()) {
            switch (block) {
                case Condition c -> condition(c, null, paths);
                case ConditionGroup g -> g.conditions().forEach(c -> condition(c, g.subject(), paths));
            }
        }
        return paths;
    }

    private static void condition(Condition condition, @Nullable Context groupSubject, Set<ReadPath> paths) {
        Context subject = condition.subject() != null ? condition.subject() : groupSubject;
        predicate(condition.predicate(), List.of(), false, subject != null ? subject : new Self(), paths);
    }

    /** atLink: base ends on a link (a count over links), which a subject here starts from. */
    private static void predicate(@Nullable Predicate predicate, List<UUID> base, boolean atLink, @Nullable Context inherited, Set<ReadPath> paths) {
        if (predicate == null) return;
        Context subject = predicate.subject() != null ? predicate.subject() : inherited;
        if (subject != null) paths.add(path(base, atLink, subject));
        switch (predicate) {
            case TotalityPredicate t -> t.subPredicates().forEach(sub -> predicate(sub, base, atLink, subject, paths));
            case CountedPredicate cp -> {
                ReadPath counted = path(base, atLink, subject);
                perInstance(cp.subPredicate(), counted.perspectives(), endsOnLink(subject), paths);
            }
            default -> { /* a leaf reads its subject, added above */ }
        }
    }

    /**
     * A counting condition's test, per counted item: one with its own subject starts from that item; a group's tests
     * each the same way; a bare test reads the counted value itself, already a path.
     */
    private static void perInstance(Predicate predicate, List<UUID> instanceBase, boolean atLink, Set<ReadPath> paths) {
        if (predicate.subject() != null) predicate(predicate, instanceBase, atLink, null, paths);
        else if (predicate instanceof TotalityPredicate t) t.subPredicates().forEach(sub -> perInstance(sub, instanceBase, atLink, paths));
    }

    /**
     * Whether a subject ends standing on a link (or one of its properties): its last step through a link is onto the
     * link, not on to its far item.
     */
    private static boolean endsOnLink(Context subject) {
        boolean onLink = false;
        Context step = subject;
        while (true) {
            switch (step) {
                case StepToItem s -> {
                    onLink = false;
                    step = s.next();
                }
                case StepToLink s -> {
                    onLink = true;
                    step = s.next();
                }
                case null, default -> {
                    return onLink;
                }
            }
        }
    }

    /**
     * atLink: base ends on a link -- a property read first is the link's, and a StepToItem first goes through it to its
     * far item (already the base's last perspective), not through another link.
     */
    private static ReadPath path(List<UUID> base, boolean atLink, Context subject) {
        List<UUID> perspectives = new ArrayList<>(base);
        Context step = subject;
        boolean onLink = atLink;
        while (true) {
            switch (step) {
                case StepToItem s -> {
                    if (!onLink) perspectives.add(s.linkPerspectiveId());
                    onLink = false;
                    step = s.next();
                }
                case StepToLink s -> {
                    perspectives.add(s.linkPerspectiveId());
                    onLink = true;
                    step = s.next();
                }
                case StepToProperty s -> {
                    return new ReadPath(perspectives, s.propertyId(), onLink);
                }
                case StepToStateMachine s -> {
                    return new ReadPath(perspectives, s.stateMachineId());
                }
                // A step with no next (null) ends on what it reached, as Self does.
                case null -> {
                    return new ReadPath(perspectives, null);
                }
                case Self _ -> {
                    return new ReadPath(perspectives, null);
                }
            }
        }
    }

}
