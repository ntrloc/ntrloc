package org.ntrloc.graph.access;

import org.springframework.lang.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What a pipeline reads, as paths from the item it categorizes (docs/ntrloc-pipeline-links-plan.md step 2): the link
 * perspectives stepped through, in order, and what's read at the end -- a property, a state machine's state, or
 * (null) the linked items themselves. Subjects resolve as SignalEvaluator resolves them: a predicate's own subject
 * replaces the one it would inherit, and a counting condition's sub-test with a subject of its own starts from each
 * item it counts.
 */
public final class ReadPaths {

    /** perspectives: stepped through from the categorized item, in order; fact: what's read at the end, or null. */
    public record ReadPath(List<UUID> perspectives, @Nullable UUID fact) {
        public ReadPath {
            perspectives = List.copyOf(perspectives);
        }
    }

    private ReadPaths() {
    }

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
        predicate(condition.predicate(), List.of(), subject != null ? subject : new Self(), paths);
    }

    private static void predicate(@Nullable Predicate predicate, List<UUID> base, @Nullable Context inherited, Set<ReadPath> paths) {
        if (predicate == null) return;
        Context subject = predicate.subject() != null ? predicate.subject() : inherited;
        if (subject != null) paths.add(path(base, subject));
        switch (predicate) {
            case TotalityPredicate t -> t.subPredicates().forEach(sub -> predicate(sub, base, subject, paths));
            case CountedPredicate cp -> {
                // Per counted item: a sub-test with its own subject, or a group of them, starts from that item; a bare
                // test reads the counted value itself, already a path above.
                Predicate sub = cp.subPredicate();
                List<UUID> instanceBase = concat(base, perspectivesOf(subject));
                if (sub.subject() != null) predicate(sub, instanceBase, null, paths);
                else if (sub instanceof TotalityPredicate || sub instanceof CountedPredicate) predicate(sub, instanceBase, new Self(), paths);
            }
            default -> { /* a leaf reads its subject, added above */ }
        }
    }

    private static ReadPath path(List<UUID> base, Context subject) {
        List<UUID> perspectives = new ArrayList<>(base);
        Context step = subject;
        while (true) {
            switch (step) {
                case StepToItem s -> {
                    perspectives.add(s.linkPerspectiveId());
                    step = s.next();
                }
                case StepToLink s -> {
                    perspectives.add(s.linkPerspectiveId());
                    step = s.next();
                }
                case StepToProperty s -> {
                    return new ReadPath(perspectives, s.propertyId());
                }
                case StepToStateMachine s -> {
                    return new ReadPath(perspectives, s.stateMachineId());
                }
                case Self _ -> {
                    return new ReadPath(perspectives, null);
                }
            }
        }
    }

    private static List<UUID> perspectivesOf(Context subject) {
        return path(List.of(), subject).perspectives();
    }

    private static List<UUID> concat(List<UUID> a, List<UUID> b) {
        List<UUID> joined = new ArrayList<>(a);
        joined.addAll(b);
        return joined;
    }
}
