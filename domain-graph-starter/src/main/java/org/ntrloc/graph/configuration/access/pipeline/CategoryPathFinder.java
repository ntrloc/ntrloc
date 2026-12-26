/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.CarrierBlock;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.Select;
import org.ntrloc.graph.configuration.access.lang.SetCategories;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.ConditionGroup;
import org.ntrloc.graph.configuration.access.lang.Context;
import org.ntrloc.graph.configuration.access.lang.predicate.CountedPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.ntrloc.graph.configuration.access.lang.PredicateEvaluator;
import org.ntrloc.graph.configuration.access.lang.Quantity;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.SignalBlock;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.TotalityPredicate;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Walks an item type's category pipelines backwards: which of the item's own property values would give it one of the
 * wanted categories. Each path found is the conditions on the gate of a block that adds such a category, as subject (a
 * property) and predicate, with a value meeting each that the caller may set -- and is kept only if evaluating the
 * pipelines forwards, with those values, really does give the category. So a path is never a guess; the forward check
 * stays the authority, this only says how to get there.
 *
 * <p>Covers what a first pass needs: conditions on the item's own properties (not through links, items or
 * state machines), with gates of ALL or ANY. Anything else is skipped -- no path is offered for it, never a
 * wrong one.
 */
@Component
public class CategoryPathFinder {

    /**
     * One condition on a path: the property, the predicate it must meet, and a value that does.
     *
     * @param propertyId the property
     * @param predicate the predicate it must meet
     * @param value a value that meets it
     */
    public record Step(UUID propertyId, Predicate predicate, Object value) {}

    /**
     * A way to the category: every step, from the properties as they are now (steps already met are left out).
     *
     * @param categoryId the category
     * @param steps every step
     */
    public record Path(UUID categoryId, List<Step> steps) {}

    private final PipelineSource pipelineSource;
    private final RegisterStoreReader registerStore;

    /**
     * Creates the finder.
     *
     * @param pipelineSource finds pipelines
     * @param registerStore reads items
     */
    public CategoryPathFinder(PipelineSource pipelineSource, RegisterStoreReader registerStore) {
        this.pipelineSource = pipelineSource;
        this.registerStore = registerStore;
    }

    /**
     * The categories the type's pipelines give an item with these properties.
     *
     * @param itemTypeId the item type
     * @param properties the item's properties
     * @return the categories
     */
    public Set<UUID> categories(UUID itemTypeId, Map<UUID, Object> properties) {
        return categories(pipelineSource.pipelinesFor(itemTypeId), properties);
    }

    /**
     * The categories these pipelines (a type's, as live or a changeset has them) give an item with these properties.
     *
     * @param pipelines the pipelines
     * @param properties the item's properties
     * @return the categories
     */
    public Set<UUID> categories(List<Pipeline> pipelines, Map<UUID, Object> properties) {
        Set<UUID> categories = new LinkedHashSet<>();
        for (Pipeline pipeline : pipelines) {
            categories.addAll(PipelineEvaluator.evaluate(pipeline, properties, UUID.randomUUID(), registerStore));
        }
        return categories;
    }

    /**
     * The ways an item of this type, with these properties, gets one of the wanted categories: empty when it
     * already has one, or when no supported path exists. {@code candidates} offers values to try for a property
     * (its list's values, say); {@code settable} says whether the caller may set it to one.
     *
     * @param itemTypeId the item type
     * @param wanted the categories wanted
     * @param properties the item's properties
     * @param candidates values to try for a property
     * @param settable whether the caller may set a property to a value
     * @return the paths
     */
    public List<Path> pathsTo(UUID itemTypeId, Set<UUID> wanted, Map<UUID, Object> properties,
                              Function<UUID, List<Object>> candidates, BiPredicate<UUID, Object> settable) {
        return pathsTo(pipelineSource.pipelinesFor(itemTypeId), wanted, properties, candidates, settable);
    }

    /**
     * As above, through these pipelines (a type's, as live or a changeset has them).
     *
     * @param pipelines the pipelines
     * @param wanted the categories wanted
     * @param properties the item's properties
     * @param candidates values to try for a property
     * @param settable whether the caller may set a property to a value
     * @return the paths
     */
    public List<Path> pathsTo(List<Pipeline> pipelines, Set<UUID> wanted, Map<UUID, Object> properties,
                              Function<UUID, List<Object>> candidates, BiPredicate<UUID, Object> settable) {
        if (categories(pipelines, properties).stream().anyMatch(wanted::contains)) return List.of();
        Map<List<Step>, Path> paths = new LinkedHashMap<>();
        for (Pipeline pipeline : pipelines) {
            Map<UUID, Resolved> conditions = conditions(pipeline.topLevelSignals());
            for (Adder adder : adders(pipeline, wanted)) {
                addPaths(adder, conditions, pipelines, properties, candidates, settable, paths);
            }
        }
        return List.copyOf(paths.values());
    }

    /** Each way of opening the adder's gate that, applied to the item, really gives it the category. */
    private void addPaths(Adder adder, Map<UUID, Resolved> conditions, List<Pipeline> pipelines, Map<UUID, Object> properties,
                          Function<UUID, List<Object>> candidates, BiPredicate<UUID, Object> settable, Map<List<Step>, Path> paths) {
        for (List<UUID> pins : alternatives(adder.gate())) {
            List<Step> steps = steps(pins, conditions, properties, candidates, settable);
            if (steps == null || steps.isEmpty()) continue;
            Map<UUID, Object> with = new HashMap<>(properties);
            steps.forEach(s -> with.put(s.propertyId(), s.value()));
            if (categories(pipelines, with).contains(adder.categoryId())) paths.putIfAbsent(steps, new Path(adder.categoryId(), steps));
        }
    }

    /**
     * Every category some block of the type's pipelines can give an item, whatever it takes.
     *
     * @param itemTypeId the item type
     * @return the categories
     */
    public Set<UUID> categoriesGiven(UUID itemTypeId) {
        return categoriesGiven(pipelineSource.pipelinesFor(itemTypeId));
    }

    /**
     * As above, for these pipelines (a type's, as live or a changeset has them).
     *
     * @param pipelines the pipelines
     * @return the categories
     */
    public static Set<UUID> categoriesGiven(List<Pipeline> pipelines) {
        Set<UUID> given = new LinkedHashSet<>();
        for (Pipeline pipeline : pipelines) {
            for (CarrierBlock block : pipeline.carrierBlocks()) {
                switch (block) {
                    case AddCategories b -> given.addAll(b.categoryIds());
                    case SetCategories b -> given.addAll(b.categoryIds());
                    case Select s -> s.adds().forEach(row -> given.addAll(row.categoryIds()));
                    default -> { /* removes, filters, start and end give nothing */ }
                }
            }
        }
        return given;
    }

    /** A block that adds one of the wanted categories, and the gate it fires on. */
    private record Adder(UUID categoryId, Gate gate) {}

    private static List<Adder> adders(Pipeline pipeline, Set<UUID> wanted) {
        List<Adder> adders = new ArrayList<>();
        for (CarrierBlock block : pipeline.carrierBlocks()) {
            switch (block) {
                case AddCategories b -> addFor(b.categoryIds(), b.gate(), wanted, adders);
                case SetCategories b -> addFor(b.categoryIds(), b.gate(), wanted, adders);
                case Select s -> s.adds().forEach(row -> addFor(row.categoryIds(), rowGate(s.gate(), row.gate()), wanted, adders));
                default -> { /* removes, filters, start and end add nothing */ }
            }
        }
        return adders;
    }

    /**
     * What a Select row takes: its own gate and the Select's "if" both holding. Two ALL gates merge; otherwise the
     * row's alone (every path found is checked by evaluating it).
     */
    private static Gate rowGate(Gate select, Gate row) {
        if (select.isUnconditional()) return row;
        if (row.isUnconditional()) return select;
        if (select.quantity() != Quantity.ALL || row.quantity() != Quantity.ALL) return row;
        List<UUID> pins = new ArrayList<>(select.conditionOutputPinIds());
        row.conditionOutputPinIds().stream().filter(pin -> !pins.contains(pin)).forEach(pins::add);
        return new Gate(pins, Quantity.ALL);
    }

    private static void addFor(List<UUID> categoryIds, Gate gate, Set<UUID> wanted, List<Adder> adders) {
        categoryIds.stream().filter(wanted::contains).forEach(id -> adders.add(new Adder(id, gate)));
    }

    /**
     * The sets of condition pins that each make the gate fire: all of them (ALL), or any one (ANY). An unconditional
     * gate already fires, and NONE asks for conditions not to hold -- neither gives a path.
     */
    private static List<List<UUID>> alternatives(Gate gate) {
        if (gate.isUnconditional()) return List.of();
        return switch (gate.quantity()) {
            case ALL -> List.of(gate.conditionOutputPinIds());
            case ANY -> gate.conditionOutputPinIds().stream().map(List::of).toList();
            case NONE -> List.of();
        };
    }

    /** A condition with the property it reads (null: not one of the item's own properties). */
    private record Resolved(UUID propertyId, Predicate predicate) {}

    private static Map<UUID, Resolved> conditions(List<SignalBlock> signals) {
        Map<UUID, Resolved> conditions = new HashMap<>();
        for (SignalBlock block : signals) {
            switch (block) {
                case Condition c -> conditions.put(c.id(), resolve(c, null));
                case ConditionGroup g -> g.conditions().forEach(c -> conditions.put(c.id(), resolve(c, g.subject())));
            }
        }
        return conditions;
    }

    /**
     * The subject the condition's predicate reads, as SignalEvaluator works it out: the predicate's own, else the
     * condition's, else the group's, else Self.
     */
    private static Resolved resolve(Condition condition, Context groupSubject) {
        Predicate predicate = condition.predicate();
        Context subject = subjectOf(predicate, condition, groupSubject);
        boolean single = !(predicate instanceof TotalityPredicate || predicate instanceof CountedPredicate);
        if (single && subject instanceof StepToProperty step && !step.each() && (step.next() == null || step.next() instanceof Self)) {
            return new Resolved(step.propertyId(), predicate);
        }
        return new Resolved(null, predicate);
    }

    private static Context subjectOf(Predicate predicate, Condition condition, Context groupSubject) {
        if (predicate.subject() != null) return predicate.subject();
        if (condition.subject() != null) return condition.subject();
        return groupSubject != null ? groupSubject : new Self();
    }

    /**
     * A value for each condition not already met, or null when some condition can't be met (or isn't supported). An
     * otherwise pin is no condition: like a NONE gate, it asks for conditions not to hold, which no value gives.
     */
    private static List<Step> steps(List<UUID> pins, Map<UUID, Resolved> conditions, Map<UUID, Object> properties,
                                    Function<UUID, List<Object>> candidates, BiPredicate<UUID, Object> settable) {
        List<Step> steps = new ArrayList<>();
        for (UUID pin : pins) {
            Resolved condition = conditions.get(pin);
            if (condition == null || condition.propertyId() == null) return null;
            UUID propertyId = condition.propertyId();
            if (meets(condition.predicate(), properties.get(propertyId))) continue;
            Object value = witness(condition.predicate(), candidates.apply(propertyId), v -> settable.test(propertyId, v));
            if (value == null) return null;
            steps.add(new Step(propertyId, condition.predicate(), value));
        }
        return steps;
    }

    private static Object witness(Predicate predicate, List<Object> candidates, java.util.function.Predicate<Object> settable) {
        List<Object> tried = new ArrayList<>();
        if (predicate instanceof StringEqualsPredicate p) tried.add(p.value());
        tried.addAll(candidates);
        return tried.stream().filter(v -> meets(predicate, v) && settable.test(v)).findFirst().orElse(null);
    }

    private static boolean meets(Predicate predicate, Object value) {
        try {
            return PredicateEvaluator.evaluate(predicate, value, null);
        } catch (ClassCastException | IllegalArgumentException _) {
            return false; // a candidate of the wrong shape for this predicate
        }
    }
}
