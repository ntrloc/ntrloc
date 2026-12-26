/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import org.ntrloc.graph.configuration.access.lang.predicate.CountedPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.ntrloc.graph.configuration.access.lang.predicate.TotalityPredicate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Evaluates a condition pin, wherever its condition sits, when a gate asks for it. */
public final class SignalEvaluator {

    private SignalEvaluator() {
    }

    /**
     * Whether a gate holds, with no resolver: a subject needing a read beyond the item throws
     * UnsupportedOperationException.
     *
     * @param gate when it fires
     * @param topLevelSignals the conditions gates can reach
     * @param selfProperties the pipeline's own item's properties
     * @param selfId the pipeline's own item
     * @return whether it holds
     */
    public static boolean evaluateGate(Gate gate, List<SignalBlock> topLevelSignals,
                                        Map<UUID, Object> selfProperties, UUID selfId) {
        return evaluateGate(gate, topLevelSignals, selfProperties, selfId, FactResolver.unsupported());
    }

    /**
     * Whether a pin holds, with no resolver.
     *
     * @param pinId the pin
     * @param topLevelSignals the conditions gates can reach
     * @param selfProperties the pipeline's own item's properties
     * @param selfId the pipeline's own item
     * @return whether it holds
     */
    public static boolean evaluatePin(UUID pinId, List<SignalBlock> topLevelSignals,
                                       Map<UUID, Object> selfProperties, UUID selfId) {
        return evaluatePin(pinId, topLevelSignals, selfProperties, selfId, FactResolver.unsupported());
    }

    /**
     * Whether a carrier block's gate holds: its pins combined by its quantity. An unconditional gate always holds.
     *
     * @param gate when it fires
     * @param topLevelSignals the conditions gates can reach
     * @param selfProperties the pipeline's own item's properties
     * @param selfId the pipeline's own item
     * @param facts answers reads beyond the item
     * @return whether it holds
     */
    public static boolean evaluateGate(Gate gate, List<SignalBlock> topLevelSignals,
                                        Map<UUID, Object> selfProperties, UUID selfId, FactResolver facts) {
        if (gate.isUnconditional()) return true;
        return evaluateQuantity(gate.quantity(), gate.conditionOutputPinIds(),
                pinId -> evaluatePin(pinId, topLevelSignals, selfProperties, selfId, facts));
    }

    /**
     * Whether a pin holds.
     *
     * @param pinId the pin
     * @param topLevelSignals the conditions gates can reach
     * @param selfProperties the pipeline's own item's properties
     * @param selfId the pipeline's own item
     * @param facts answers reads beyond the item
     * @return whether it holds
     */
    public static boolean evaluatePin(UUID pinId, List<SignalBlock> topLevelSignals,
                                       Map<UUID, Object> selfProperties, UUID selfId, FactResolver facts) {
        ContextResolver.Scope self = ContextResolver.atItem(selfId, selfProperties, facts);
        for (SignalBlock block : topLevelSignals) {
            Optional<Boolean> value = switch (block) {
                case Condition c -> conditionPin(c, pinId, self, selfId, facts);
                case ConditionGroup g -> groupPin(g, pinId, self, selfId, facts);
            };
            if (value.isPresent()) return value.get();
        }
        throw new IllegalArgumentException("No signal pin found for id " + pinId);
    }

    /** The value of pinId if it's this condition's (its own, or its otherwise); empty if it isn't. */
    private static Optional<Boolean> conditionPin(Condition c, UUID pinId, ContextResolver.Scope self, UUID selfId, FactResolver facts) {
        if (c.id().equals(pinId)) return Optional.of(evaluateCondition(c, null, self, selfId, facts));
        if (pinId.equals(c.otherwiseId())) return Optional.of(!evaluateCondition(c, null, self, selfId, facts));
        return Optional.empty();
    }

    /**
     * The value of pinId if it's this group's (one of its conditions', or its otherwise); empty if it isn't. A member
     * condition with no subject of its own inherits the group's -- the same DRY/inheritance relationship a predicate
     * has with whatever contains it.
     */
    private static Optional<Boolean> groupPin(ConditionGroup g, UUID pinId, ContextResolver.Scope self, UUID selfId, FactResolver facts) {
        if (pinId.equals(g.otherwiseId())) {
            return Optional.of(g.conditions().stream().noneMatch(c -> evaluateCondition(c, g.subject(), self, selfId, facts)));
        }
        return g.conditions().stream().filter(c -> c.id().equals(pinId)).findFirst()
                .map(c -> evaluateCondition(c, g.subject(), self, selfId, facts));
    }

    /**
     * inherited: the enclosing group's subject, or null. scope: where evaluation is rooted, the pipeline's item or a
     * counted instance.
     */
    private static boolean evaluateCondition(Condition condition, Context inherited, ContextResolver.Scope scope,
                                              UUID selfId, FactResolver facts) {
        // Falls all the way back to Self only once nothing anywhere above actually supplied one -- the
        // one root default nothing could ever further inherit from, the same way an un-contexted
        // signal always resolved against the item itself.
        Context subject = condition.subject();
        if (subject == null) {
            subject = inherited != null ? inherited : new Self();
        }
        return evaluatePredicate(condition.predicate(), subject, scope, selfId, facts);
    }

    // subject is the inherited subject from whatever contains this predicate (a Condition, or an
    // enclosing TotalityPredicate/CountedPredicate's own effective subject) -- used only when the
    // predicate has none of its own. See Predicate's own comment on why this is universal, not
    // special-cased per kind.
    private static boolean evaluatePredicate(Predicate predicate, Context inherited, ContextResolver.Scope scope,
                                              UUID selfId, FactResolver facts) {
        Context subject = predicate.subject() != null ? predicate.subject() : inherited;
        return switch (predicate) {
            case TotalityPredicate t -> evaluateQuantity(t.quantity(), t.subPredicates(),
                    sub -> evaluatePredicate(sub, subject, scope, selfId, facts));
            case CountedPredicate cp -> evaluateCountedPredicate(cp, subject, scope, selfId, facts);
            default -> evaluateAgainstSingleValue(predicate, subject, scope, selfId);
        };
    }

    /** Every other predicate kind tests exactly one resolved value -- see PredicateEvaluator. */
    private static boolean evaluateAgainstSingleValue(Predicate predicate, Context subject, ContextResolver.Scope scope,
                                                      UUID selfId) {
        List<ContextResolver.Instance> instances = scope.resolve(subject);
        if (instances.size() > 1) {
            // An each-containing subject outside a CountedPredicate has nowhere to put more than one
            // resolved value -- CountedPredicate's own constructor requires `each` in the chain
            // precisely because it's the only predicate kind built to consume more than one.
            throw new IllegalStateException("Subject resolved to more than one instance outside a CountedPredicate: " + subject);
        }
        Object value = instances.isEmpty() ? null : instances.getFirst().value();
        return PredicateEvaluator.evaluate(predicate, value, selfId);
    }

    /**
     * Counts the instances the subject reaches for which subPredicate holds, and tests the count. Each instance is
     * evaluated on its own value, so it stays correlated.
     */
    private static boolean evaluateCountedPredicate(CountedPredicate cp, Context subject, ContextResolver.Scope scope,
                                                     UUID selfId, FactResolver facts) {
        List<ContextResolver.Instance> instances = scope.resolve(subject);
        int fired = 0;
        for (ContextResolver.Instance instance : instances) {
            if (evaluateAtInstance(cp.subPredicate(), instance, selfId, facts) != cp.countsFailing()) fired++;
        }
        // countPredicate never has a meaningful subject of its own to inherit -- it always compares
        // directly against the fired count, an ordinary Integer fed through the exact same
        // NumberPredicate dispatch every other numeric comparison already uses.
        return PredicateEvaluator.evaluate(cp.countPredicate(), fired, selfId);
    }

    /** A predicate at one instance: on its value, or, with a subject of its own, resolved from its item. */
    private static boolean evaluateAtInstance(Predicate predicate, ContextResolver.Instance instance, UUID selfId, FactResolver facts) {
        if (predicate.subject() != null) {
            ContextResolver.Scope scope = instance.link() != null
                    ? ContextResolver.atLink(instance.link(), facts)
                    : ContextResolver.atItem(instance.itemId(), facts.propertiesOfItem(instance.itemId()), facts);
            return evaluatePredicate(predicate, null, scope, selfId, facts);
        }
        // A group with no subject of its own: each of its tests at this same instance -- one of its own resolved fresh,
        // a bare one against the instance's value. (A CountedPredicate always has a subject.)
        if (predicate instanceof TotalityPredicate t) {
            return evaluateQuantity(t.quantity(), t.subPredicates(), sub -> evaluateAtInstance(sub, instance, selfId, facts));
        }
        return PredicateEvaluator.evaluate(predicate, instance.value(), selfId);
    }

    /** Whether the quantity holds over the items, testing lazily and stopping as soon as it's decided. */
    private static <T> boolean evaluateQuantity(Quantity quantity, List<T> items, java.util.function.Predicate<T> test) {
        for (T item : items) {
            boolean value = test.test(item);
            switch (quantity) {
                case ANY -> { if (value) return true; }
                case ALL -> { if (!value) return false; }
                case NONE -> { if (value) return false; }
            }
        }
        return quantity != Quantity.ANY;
    }
}
