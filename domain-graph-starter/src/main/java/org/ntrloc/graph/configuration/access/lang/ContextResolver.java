/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import org.springframework.lang.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Resolves a Context chain to the value a Predicate should test, from the item currently being
// evaluated: its own properties, a state machine's state, the items it's linked to, and its links
// themselves (with their own properties and far items).
public final class ContextResolver {

    private ContextResolver() {
    }

    public static Object resolve(Context context, Map<UUID, Object> selfProperties) {
        if (context instanceof StepToProperty step && !step.each() && step.next() instanceof Self) {
            return selfProperties.get(step.propertyId());
        }
        throw new UnsupportedOperationException("ContextResolver does not yet support " + context);
    }

    // One leaf reached by walking a Context chain, flattening every `each` step along the way --
    // itemId is the item the chain was actually standing on when it produced value, which is what a
    // CountedPredicate's own subPredicate/countPredicate need when THEY declare a fresh subject of
    // their own (rather than inheriting): that fresh subject resolves relative to *this* item, not
    // the pipeline's original root. See CountedPredicate's own comment and SignalEvaluator's own
    // evaluateCountedPredicate for how this gets used.
    //
    // link: the link the chain ended on, or on one of whose properties -- what a fresh subject resolves from at this
    // instance instead of an item (see atLink); null when it ended on an item or an item's fact.
    public record Instance(UUID itemId, Object value, @Nullable FactResolver.LinkRef link) {
        public Instance(UUID itemId, Object value) {
            this(itemId, value, null);
        }
    }

    // Where a subject is resolved from: an item (the pipeline's own, or one a count stepped to), or a link a count
    // over links stands on.
    @FunctionalInterface
    public interface Scope {
        List<Instance> resolve(Context subject);
    }

    public static Scope atItem(UUID itemId, Map<UUID, Object> itemProperties, FactResolver facts) {
        return subject -> resolveInstances(subject, itemId, itemProperties, facts);
    }

    public static Scope atLink(FactResolver.LinkRef link, FactResolver facts) {
        return subject -> resolveFromLink(subject, link, facts);
    }

    // The multi-instance-traversal counterpart to resolve() above -- always returns a list, flattening
    // one branch per instance at every `each` step and continuing deterministically (asserting at
    // most one target) through a non-each step. A chain with zero `each` steps anywhere always
    // returns exactly one Instance (or zero, if a deterministic step along the way had nothing to
    // step to -- a dead branch, not an error): this is a strict superset of what resolve() answers,
    // kept as a second method rather than a replacement so every existing self-property-only caller
    // (and its tests) keeps working completely unchanged.
    //
    // itemId/itemProperties is the item the chain is CURRENTLY standing on -- the pipeline's own root
    // on the first call, and whatever item a prior StepToItem landed on for every recursive call
    // after that. facts answers everything beyond that one item's own already-known properties.
    public static List<Instance> resolveInstances(Context context, UUID itemId, Map<UUID, Object> itemProperties, FactResolver facts) {
        return switch (context) {
            case Self _ -> List.of(new Instance(itemId, itemId));
            case StepToProperty step -> resolvePropertyStep(step, itemId, itemProperties);
            case StepToStateMachine step -> List.of(new Instance(itemId, facts.currentStateId(itemId, step.stateMachineId())));
            case StepToItem step -> resolveItemStep(step, itemId, facts);
            case StepToLink step -> resolveLinkStep(step, itemId, facts);
        };
    }

    // Onto the item's links on the perspective: one branch per link, or for a step without `each`, the one (if any).
    private static List<Instance> resolveLinkStep(StepToLink step, UUID itemId, FactResolver facts) {
        List<FactResolver.LinkRef> links = facts.linksOf(itemId, step.linkPerspectiveId());
        if (!step.each() && links.size() > 1) {
            throw new UnsupportedOperationException("Flattening a to-many step without `each` is not yet supported: " + step);
        }
        List<Instance> results = new ArrayList<>();
        for (FactResolver.LinkRef link : links) results.addAll(resolveFromLink(step.next(), link, facts));
        return results;
    }

    // From a link: the link itself (Self), one of its own properties, or -- a StepToItem, through this same link --
    // the item at its far end, and on from there.
    private static List<Instance> resolveFromLink(Context context, FactResolver.LinkRef link, FactResolver facts) {
        return switch (context) {
            case Self _ -> List.of(new Instance(link.linkId(), link.linkId(), link));
            case StepToProperty step when !step.each() && step.next() instanceof Self ->
                    List.of(new Instance(link.linkId(), facts.propertiesOfLink(link.linkId()).get(step.propertyId()), link));
            case StepToItem step -> resolveInstances(step.next(), link.farItemId(), facts.propertiesOfItem(link.farItemId()), facts);
            default -> throw new UnsupportedOperationException("ContextResolver does not yet support " + context + " on a link");
        };
    }

    private static List<Instance> resolvePropertyStep(StepToProperty step, UUID itemId, Map<UUID, Object> itemProperties) {
        if (step.each()) {
            throw new UnsupportedOperationException("ContextResolver does not yet support each on " + step);
        }
        if (!(step.next() instanceof Self)) {
            throw new UnsupportedOperationException("ContextResolver does not yet support " + step);
        }
        return List.of(new Instance(itemId, itemProperties.get(step.propertyId())));
    }

    private static List<Instance> resolveItemStep(StepToItem step, UUID itemId, FactResolver facts) {
        List<UUID> targets = facts.linkedItemIds(itemId, step.linkPerspectiveId());
        if (!step.each()) {
            if (targets.size() > 1) {
                throw new UnsupportedOperationException(
                        "Flattening a to-many step without `each` is not yet supported: " + step);
            }
            if (targets.isEmpty()) {
                return List.of();
            }
            UUID target = targets.getFirst();
            return resolveInstances(step.next(), target, facts.propertiesOfItem(target), facts);
        }
        List<Instance> results = new ArrayList<>();
        for (UUID target : targets) {
            results.addAll(resolveInstances(step.next(), target, facts.propertiesOfItem(target), facts));
        }
        return results;
    }
}
