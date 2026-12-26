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

/**
 * Resolves a Context chain to the value a Predicate should test, from the item currently being evaluated: its own
 * properties, a state machine's state, the items it's linked to, and its links themselves (with their own properties
 * and far items).
 */
public final class ContextResolver {

    private ContextResolver() {
    }

    /**
     * Resolves a subject against the pipeline's own item's properties.
     *
     * @param context what to read
     * @param selfProperties the pipeline's own item's properties
     * @return the value
     */
    public static Object resolve(Context context, Map<UUID, Object> selfProperties) {
        if (context instanceof StepToProperty step && !step.each() && step.next() instanceof Self) {
            return selfProperties.get(step.propertyId());
        }
        throw new UnsupportedOperationException("ContextResolver does not yet support " + context);
    }

    /**
     * A value reached along a chain, with the item (or link) it was read on: what a counted predicate's own fresh
     * subject resolves from.
     *
     * @param itemId the item
     * @param value the value
     * @param link the link it was read on, if any
     */
    public record Instance(UUID itemId, Object value, @Nullable FactResolver.LinkRef link) {
        /**
         * An instance read on an item.
         *
         * @param itemId the item
         * @param value the value
         */
        public Instance(UUID itemId, Object value) {
            this(itemId, value, null);
        }
    }

    /**
     * Where a subject is resolved from: an item (the pipeline's own, or one a count stepped to), or a link a count over
     * links stands on.
     */
    @FunctionalInterface
    public interface Scope {
        /**
         * Every instance a subject reaches from here.
         *
         * @param subject what it reads; inherited when absent
         * @return the instances
         */
        List<Instance> resolve(Context subject);
    }

    /**
     * A scope standing on an item.
     *
     * @param itemId the item
     * @param itemProperties the item's properties
     * @param facts answers reads beyond the item
     * @return the scope
     */
    public static Scope atItem(UUID itemId, Map<UUID, Object> itemProperties, FactResolver facts) {
        return subject -> resolveInstances(subject, itemId, itemProperties, facts);
    }

    /**
     * A scope standing on a link.
     *
     * @param link the link it was read on, if any
     * @param facts answers reads beyond the item
     * @return the scope
     */
    public static Scope atLink(FactResolver.LinkRef link, FactResolver facts) {
        return subject -> resolveFromLink(subject, link, facts);
    }

    /**
     * Every instance a chain reaches, one per each-step branch, through deterministic steps otherwise; a dead branch
     * gives none. itemId and itemProperties are the item the chain stands on; facts answers the rest.
     *
     * @param context what to read
     * @param itemId the item
     * @param itemProperties the item's properties
     * @param facts answers reads beyond the item
     * @return the instances
     */
    public static List<Instance> resolveInstances(Context context, UUID itemId, Map<UUID, Object> itemProperties, FactResolver facts) {
        return switch (context) {
            case Self _ -> List.of(new Instance(itemId, itemId));
            case StepToProperty step -> resolvePropertyStep(step, itemId, itemProperties);
            case StepToStateMachine step -> List.of(new Instance(itemId, facts.currentStateId(itemId, step.stateMachineId())));
            case StepToItem step -> resolveItemStep(step, itemId, facts);
            case StepToLink step -> resolveLinkStep(step, itemId, facts);
        };
    }

    /**
     * Onto the item's links on the perspective: one branch per link, or for a step without {@code each}, the one (if any).
     */
    private static List<Instance> resolveLinkStep(StepToLink step, UUID itemId, FactResolver facts) {
        List<FactResolver.LinkRef> links = facts.linksOf(itemId, step.linkPerspectiveId());
        if (!step.each() && links.size() > 1) {
            throw new UnsupportedOperationException("Flattening a to-many step without `each` is not yet supported: " + step);
        }
        List<Instance> results = new ArrayList<>();
        for (FactResolver.LinkRef link : links) results.addAll(resolveFromLink(step.next(), link, facts));
        return results;
    }

    /**
     * From a link: the link itself (Self), one of its own properties, or -- a StepToItem, through this same link -- the
     * item at its far end, and on from there.
     */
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
