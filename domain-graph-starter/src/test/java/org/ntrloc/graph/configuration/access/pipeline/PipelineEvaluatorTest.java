package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.predicate.AddCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.CarrierBlock;
import org.ntrloc.graph.configuration.access.lang.predicate.Condition;
import org.ntrloc.graph.configuration.access.lang.predicate.ConditionGroup;
import org.ntrloc.graph.configuration.access.lang.predicate.End;
import org.ntrloc.graph.configuration.access.lang.predicate.Filter;
import org.ntrloc.graph.configuration.access.lang.predicate.Gate;
import org.ntrloc.graph.configuration.access.lang.predicate.IsFalsePredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.IsTruePredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Pipeline;
import org.ntrloc.graph.configuration.access.lang.predicate.PipelineEvaluator;
import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Quantity;
import org.ntrloc.graph.configuration.access.lang.predicate.RemoveCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.Route;
import org.ntrloc.graph.configuration.access.lang.predicate.Select;
import org.ntrloc.graph.configuration.access.lang.predicate.Self;
import org.ntrloc.graph.configuration.access.lang.predicate.SetCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.SignalBlock;
import org.ntrloc.graph.configuration.access.lang.predicate.Start;
import org.ntrloc.graph.configuration.access.lang.predicate.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.StringListIncludesPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.TotalityPredicate;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// First evaluator slice: an item's categories driven by a property change on the item itself -- the
// same scenario the retired RuleAppliedCategory mechanism covered, now via the pipeline's own
// Context/Predicate/carrier model instead of a DMN decision. Each test builds its own throwaway
// Pipeline; selfId is a plain random UUID throughout since none of these scenarios touch
// IdentityPredicate.
class PipelineEvaluatorTest {

    private final UUID propertyId = UUID.randomUUID();
    private final UUID categoryId = UUID.randomUUID();
    private final UUID selfId = UUID.randomUUID();

    private Condition propertyEquals(String value) {
        return new Condition(UUID.randomUUID(), new StepToProperty(propertyId, false, new Self()),
                new StringEqualsPredicate(null, value));
    }

    private Pipeline singleGatedCarrier(Condition gateCondition, CarrierBlock carrier) {
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(gateCondition), List.of(carrier), start, end, List.of(
                new Route(start.id(), List.of(carrier.id())),
                new Route(carrier.id(), List.of(end.id()))));
    }

    @Test
    void addCategories_firesWhenItsOwnPropertyMatchesTheGate() {
        Condition gate = propertyEquals("OUT_OF_STOCK");
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(categoryId));
        Pipeline pipeline = singleGatedCarrier(gate, add);

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(propertyId, "OUT_OF_STOCK"), selfId);

        assertThat(result).containsExactly(categoryId);
    }

    @Test
    void addCategories_doesNotFireWhenItsOwnPropertyDoesNotMatchTheGate() {
        Condition gate = propertyEquals("OUT_OF_STOCK");
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(categoryId));
        Pipeline pipeline = singleGatedCarrier(gate, add);

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(propertyId, "IN_STOCK"), selfId);

        assertThat(result).isEmpty();
    }

    @Test
    void removeCategories_dropsTheCategoryWhenItsGateFires() {
        Condition gate = propertyEquals("IN_STOCK");
        UUID otherCategory = UUID.randomUUID();
        AddCategories seed = new AddCategories(UUID.randomUUID(), null, List.of(categoryId, otherCategory));
        RemoveCategories remove = new RemoveCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(gate), List.of(seed, remove), start, end, List.of(
                new Route(start.id(), List.of(seed.id())),
                new Route(seed.id(), List.of(remove.id())),
                new Route(remove.id(), List.of(end.id()))));

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(propertyId, "IN_STOCK"), selfId);

        assertThat(result).containsExactly(otherCategory);
    }

    @Test
    void setCategories_replacesWhateverCarrierItReceivesWhenItsGateFires() {
        Condition gate = propertyEquals("DISCONTINUED");
        UUID discontinuedCategory = UUID.randomUUID();
        AddCategories seed = new AddCategories(UUID.randomUUID(), null, List.of(categoryId));
        SetCategories set = new SetCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(discontinuedCategory));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(gate), List.of(seed, set), start, end, List.of(
                new Route(start.id(), List.of(seed.id())),
                new Route(seed.id(), List.of(set.id())),
                new Route(set.id(), List.of(end.id()))));

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(propertyId, "DISCONTINUED"), selfId);

        assertThat(result).containsExactly(discontinuedCategory);
    }

    @Test
    void anUnwiredCarrier_alwaysFiresRegardlessOfAnyPropertyValue() {
        AddCategories add = new AddCategories(UUID.randomUUID(), null, List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())),
                new Route(add.id(), List.of(end.id()))));

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(), selfId);

        assertThat(result).containsExactly(categoryId);
    }

    @Test
    void filter_passesItsCarrierThroughUnchangedWhenItsSignalIsOn() {
        Condition gate = propertyEquals("IN_STOCK");
        AddCategories seed = new AddCategories(UUID.randomUUID(), null, List.of(categoryId));
        Filter filter = new Filter(UUID.randomUUID(), Gate.of(gate.id()));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(gate), List.of(seed, filter), start, end, List.of(
                new Route(start.id(), List.of(seed.id())),
                new Route(seed.id(), List.of(filter.id())),
                new Route(filter.id(), List.of(end.id()))));

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(propertyId, "IN_STOCK"), selfId);

        assertThat(result).containsExactly(categoryId);
    }

    @Test
    void filter_producesAnEmptyCarrierWhenItsSignalIsOff() {
        Condition gate = propertyEquals("IN_STOCK");
        AddCategories seed = new AddCategories(UUID.randomUUID(), null, List.of(categoryId));
        Filter filter = new Filter(UUID.randomUUID(), Gate.of(gate.id()));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(gate), List.of(seed, filter), start, end, List.of(
                new Route(start.id(), List.of(seed.id())),
                new Route(seed.id(), List.of(filter.id())),
                new Route(filter.id(), List.of(end.id()))));

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(propertyId, "OUT_OF_STOCK"), selfId);

        assertThat(result).isEmpty();
    }

    @Test
    void endMerges_everyCarrierThatArrivesFromDistinctBranchesByUnion() {
        // Fan-out from Start into two independent AddCategories, each unconditional, both routed
        // straight to End -- End's own comment says it's the union of every carrier that ever
        // arrives, not last-write-wins.
        UUID categoryA = UUID.randomUUID();
        UUID categoryB = UUID.randomUUID();
        AddCategories addA = new AddCategories(UUID.randomUUID(), null, List.of(categoryA));
        AddCategories addB = new AddCategories(UUID.randomUUID(), null, List.of(categoryB));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(), List.of(addA, addB), start, end, List.of(
                new Route(start.id(), List.of(addA.id(), addB.id())),
                new Route(addA.id(), List.of(end.id())),
                new Route(addB.id(), List.of(end.id()))));

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(), selfId);

        assertThat(result).containsExactlyInAnyOrder(categoryA, categoryB);
    }

    @Test
    void aBlockFedByTwoSources_mergesThemByUnionBeforeItsOwnTransform() {
        // Fan-in: two independent AddCategories feed one shared RemoveCategories -- the merge happens
        // before RemoveCategories' own transform runs, per Route's "fan-in is implicit carrier merge".
        UUID categoryA = UUID.randomUUID();
        UUID categoryB = UUID.randomUUID();
        AddCategories addA = new AddCategories(UUID.randomUUID(), null, List.of(categoryA));
        AddCategories addB = new AddCategories(UUID.randomUUID(), null, List.of(categoryB));
        RemoveCategories removeA = new RemoveCategories(UUID.randomUUID(), null, List.of(categoryA));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(), List.of(addA, addB, removeA), start, end, List.of(
                new Route(start.id(), List.of(addA.id(), addB.id())),
                new Route(addA.id(), List.of(removeA.id())),
                new Route(addB.id(), List.of(removeA.id())),
                new Route(removeA.id(), List.of(end.id()))));

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(), selfId);

        assertThat(result).containsExactly(categoryB);
    }

    @Test
    void totalityPredicateAll_gatesOnlyWhenEveryPropertyConditionHolds() {
        UUID otherPropertyId = UUID.randomUUID();
        Predicate inStock = new StringEqualsPredicate(new StepToProperty(propertyId, false, new Self()), "IN_STOCK");
        Predicate featured = new IsTruePredicate(new StepToProperty(otherPropertyId, false, new Self()));
        Condition both = new Condition(UUID.randomUUID(), null, new TotalityPredicate(null, Quantity.ALL, List.of(inStock, featured)));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(both.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(both), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())),
                new Route(add.id(), List.of(end.id()))));

        Map<UUID, Object> bothTrue = Map.of(propertyId, "IN_STOCK", otherPropertyId, true);
        Map<UUID, Object> onlyOneTrue = Map.of(propertyId, "IN_STOCK", otherPropertyId, false);

        assertThat(PipelineEvaluator.evaluate(pipeline, bothTrue, selfId)).containsExactly(categoryId);
        assertThat(PipelineEvaluator.evaluate(pipeline, onlyOneTrue, selfId)).isEmpty();
    }

    @Test
    void select_rowFiresAndAddsItsCategoryIndependently() {
        UUID genrePropertyId = UUID.randomUUID();
        UUID natureCategory = UUID.randomUUID();
        UUID weddingsCategory = UUID.randomUUID();

        Condition isNature = new Condition(UUID.randomUUID(), null, new StringListIncludesPredicate(null, "NATURE"));
        Condition isWeddings = new Condition(UUID.randomUUID(), null, new StringListIncludesPredicate(null, "WEDDINGS"));
        ConditionGroup genres = new ConditionGroup(new StepToProperty(genrePropertyId, false, new Self()), List.of(isNature, isWeddings));

        AddCategories natureRow = new AddCategories(UUID.randomUUID(), Gate.of(isNature.id()), List.of(natureCategory));
        AddCategories weddingsRow = new AddCategories(UUID.randomUUID(), Gate.of(isWeddings.id()), List.of(weddingsCategory));
        Select select = new Select(UUID.randomUUID(), null, List.of(natureRow, weddingsRow));

        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        // Only the nature row's own output is routed anywhere -- isolating that each row is its own
        // independently addressable carrier pin, not just reachable via the block's primary one.
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(genres), List.of(select), start, end, List.of(
                new Route(start.id(), List.of(select.id())),
                new Route(natureRow.id(), List.of(end.id()))));

        Set<UUID> result = PipelineEvaluator.evaluate(pipeline, Map.of(genrePropertyId, List.of("NATURE")), selfId);

        assertThat(result).containsExactly(natureCategory);
    }

    @Test
    void select_primaryPinIsOtherwise_emptyWhenARowMatched_passthroughWhenNoneDid() {
        UUID genrePropertyId = UUID.randomUUID();
        UUID baselineCategory = UUID.randomUUID();

        Condition isNature = new Condition(UUID.randomUUID(), null, new StringListIncludesPredicate(null, "NATURE"));
        Condition isWeddings = new Condition(UUID.randomUUID(), null, new StringListIncludesPredicate(null, "WEDDINGS"));
        ConditionGroup genres = new ConditionGroup(new StepToProperty(genrePropertyId, false, new Self()), List.of(isNature, isWeddings));

        AddCategories natureRow = new AddCategories(UUID.randomUUID(), Gate.of(isNature.id()), List.of(UUID.randomUUID()));
        AddCategories weddingsRow = new AddCategories(UUID.randomUUID(), Gate.of(isWeddings.id()), List.of(UUID.randomUUID()));
        Select select = new Select(UUID.randomUUID(), null, List.of(natureRow, weddingsRow));

        AddCategories seed = new AddCategories(UUID.randomUUID(), null, List.of(baselineCategory));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        // Only Select's own primary pin routes to End here -- the rows' own outputs are deliberately
        // unrouted, isolating exactly what (Otherwise) alone carries.
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(genres), List.of(seed, select), start, end, List.of(
                new Route(start.id(), List.of(seed.id())),
                new Route(seed.id(), List.of(select.id())),
                new Route(select.id(), List.of(end.id()))));

        Set<UUID> matched = PipelineEvaluator.evaluate(pipeline, Map.of(genrePropertyId, List.of("NATURE")), selfId);
        Set<UUID> unmatched = PipelineEvaluator.evaluate(pipeline, Map.of(genrePropertyId, List.of("PORTRAIT")), selfId);

        assertThat(matched).isEmpty();
        assertThat(unmatched).containsExactly(baselineCategory);
    }

    @Test
    void select_whoseIfDoesntHold_addsNothing_andPassesItemsOnThroughOtherwise() {
        UUID genrePropertyId = UUID.randomUUID();
        UUID activePropertyId = UUID.randomUUID();
        UUID natureCategory = UUID.randomUUID();
        UUID baselineCategory = UUID.randomUUID();

        Condition isNature = new Condition(UUID.randomUUID(), null, new StringListIncludesPredicate(null, "NATURE"));
        ConditionGroup genres = new ConditionGroup(new StepToProperty(genrePropertyId, false, new Self()), List.of(isNature));
        Condition active = new Condition(UUID.randomUUID(), new StepToProperty(activePropertyId, false, new Self()), new IsTruePredicate(null));

        AddCategories natureRow = new AddCategories(UUID.randomUUID(), Gate.of(isNature.id()), List.of(natureCategory));
        Select select = new Select(UUID.randomUUID(), Gate.of(active.id()), List.of(natureRow));
        AddCategories seed = new AddCategories(UUID.randomUUID(), null, List.of(baselineCategory));

        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(genres, active), List.of(seed, select), start, end, List.of(
                new Route(start.id(), List.of(seed.id())),
                new Route(seed.id(), List.of(select.id())),
                new Route(natureRow.id(), List.of(end.id())),
                new Route(select.id(), List.of(end.id()))));

        Set<UUID> natureActive = PipelineEvaluator.evaluate(pipeline, Map.of(genrePropertyId, List.of("NATURE"), activePropertyId, true), selfId);
        Set<UUID> natureInactive = PipelineEvaluator.evaluate(pipeline, Map.of(genrePropertyId, List.of("NATURE"), activePropertyId, false), selfId);

        assertThat(natureActive).containsExactlyInAnyOrder(baselineCategory, natureCategory);
        assertThat(natureInactive).containsExactly(baselineCategory);
    }

    @Test
    void select_withOneOutput_addsEveryMatchedTestsCategories_andPassesItemsOnUnchangedWhenNoneMatched() {
        UUID genrePropertyId = UUID.randomUUID();
        UUID natureCategory = UUID.randomUUID();
        UUID weddingsCategory = UUID.randomUUID();
        UUID baselineCategory = UUID.randomUUID();

        Condition isNature = new Condition(UUID.randomUUID(), null, new StringListIncludesPredicate(null, "NATURE"));
        Condition isWeddings = new Condition(UUID.randomUUID(), null, new StringListIncludesPredicate(null, "WEDDINGS"));
        ConditionGroup genres = new ConditionGroup(new StepToProperty(genrePropertyId, false, new Self()), List.of(isNature, isWeddings));
        AddCategories natureRow = new AddCategories(UUID.randomUUID(), Gate.of(isNature.id()), List.of(natureCategory));
        AddCategories weddingsRow = new AddCategories(UUID.randomUUID(), Gate.of(isWeddings.id()), List.of(weddingsCategory));
        Select select = new Select(UUID.randomUUID(), null, List.of(natureRow, weddingsRow), false);
        AddCategories seed = new AddCategories(UUID.randomUUID(), null, List.of(baselineCategory));

        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(genres), List.of(seed, select), start, end, List.of(
                new Route(start.id(), List.of(seed.id())),
                new Route(seed.id(), List.of(select.id())),
                new Route(select.id(), List.of(end.id()))));

        Set<UUID> both = PipelineEvaluator.evaluate(pipeline, Map.of(genrePropertyId, List.of("NATURE", "WEDDINGS")), selfId);
        Set<UUID> neither = PipelineEvaluator.evaluate(pipeline, Map.of(genrePropertyId, List.of("PORTRAIT")), selfId);

        assertThat(both).containsExactlyInAnyOrder(baselineCategory, natureCategory, weddingsCategory);
        assertThat(neither).containsExactly(baselineCategory);
    }

    @Test
    void select_rowsEachFeedTheirOwnFilterGatedByASharedCondition_evaluatedOnceReusedTwice() {
        // Mirrors the actual Photographer pipeline shape: <select> on genres routes whichever category
        // matched through its own <filter>, both filters sharing one condition, pulled once and reused
        // -- see SignalEvaluator's own "a condition runs at most once per evaluation" comment. The
        // shared condition here is a plain property check, standing in for "has an approved portfolio
        // photo" (that one needs CountedPredicate, not yet evaluatable -- see SignalEvaluator's own
        // UnsupportedOperationException) -- this isolates the wiring/fan-out-reuse behavior instead.
        UUID genrePropertyId = UUID.randomUUID();
        UUID approvedPropertyId = UUID.randomUUID();
        UUID natureCategory = UUID.randomUUID();
        UUID weddingsCategory = UUID.randomUUID();

        Condition isNature = new Condition(UUID.randomUUID(), null, new StringListIncludesPredicate(null, "NATURE"));
        Condition isWeddings = new Condition(UUID.randomUUID(), null, new StringListIncludesPredicate(null, "WEDDINGS"));
        ConditionGroup genres = new ConditionGroup(new StepToProperty(genrePropertyId, false, new Self()), List.of(isNature, isWeddings));
        Condition approved = new Condition(UUID.randomUUID(), new StepToProperty(approvedPropertyId, false, new Self()), new IsTruePredicate(null));

        AddCategories natureRow = new AddCategories(UUID.randomUUID(), Gate.of(isNature.id()), List.of(natureCategory));
        AddCategories weddingsRow = new AddCategories(UUID.randomUUID(), Gate.of(isWeddings.id()), List.of(weddingsCategory));
        Select select = new Select(UUID.randomUUID(), null, List.of(natureRow, weddingsRow));
        Filter natureFilter = new Filter(UUID.randomUUID(), Gate.of(approved.id()));
        Filter weddingsFilter = new Filter(UUID.randomUUID(), Gate.of(approved.id()));

        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(genres, approved), List.of(select, natureFilter, weddingsFilter),
                start, end, List.of(
                new Route(start.id(), List.of(select.id())),
                new Route(natureRow.id(), List.of(natureFilter.id())),
                new Route(weddingsRow.id(), List.of(weddingsFilter.id())),
                new Route(natureFilter.id(), List.of(end.id())),
                new Route(weddingsFilter.id(), List.of(end.id()))));

        Map<UUID, Object> natureApproved = Map.of(genrePropertyId, List.of("NATURE"), approvedPropertyId, true);
        Map<UUID, Object> natureNotApproved = Map.of(genrePropertyId, List.of("NATURE"), approvedPropertyId, false);
        Map<UUID, Object> neitherGenre = Map.of(genrePropertyId, List.of("PORTRAIT"), approvedPropertyId, true);

        assertThat(PipelineEvaluator.evaluate(pipeline, natureApproved, selfId)).containsExactly(natureCategory);
        assertThat(PipelineEvaluator.evaluate(pipeline, natureNotApproved, selfId)).isEmpty();
        assertThat(PipelineEvaluator.evaluate(pipeline, neitherGenre, selfId)).isEmpty();
    }

    // --- Otherwise pins ---

    // Each Add, in a chain from Start to End, adding its own category when its gate holds.
    private static Pipeline addsInChain(List<SignalBlock> signals, List<AddCategories> adds) {
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        List<Route> routes = new java.util.ArrayList<>();
        UUID previous = start.id();
        for (AddCategories add : adds) {
            routes.add(new Route(previous, List.of(add.id())));
            previous = add.id();
        }
        routes.add(new Route(previous, List.of(end.id())));
        return new Pipeline(UUID.randomUUID(), signals, List.copyOf(adds), start, end, routes);
    }

    private Map<UUID, Object> embargoed(Boolean value) {
        Map<UUID, Object> properties = new java.util.HashMap<>();
        properties.put(propertyId, value);
        return properties;
    }

    @Test
    void aConditionsOtherwise_holdsWhenItDoesnt_includingWhenThereIsNoValue() {
        Condition embargoedIsTrue = new Condition(UUID.randomUUID(), new StepToProperty(propertyId, false, new Self()),
                new IsTruePredicate(null), UUID.randomUUID());
        Pipeline pipeline = addsInChain(List.of(embargoedIsTrue),
                List.of(new AddCategories(UUID.randomUUID(), Gate.of(embargoedIsTrue.otherwiseId()), List.of(categoryId))));

        assertThat(PipelineEvaluator.evaluate(pipeline, embargoed(true), selfId)).isEmpty();
        assertThat(PipelineEvaluator.evaluate(pipeline, embargoed(false), selfId)).containsExactly(categoryId);
        assertThat(PipelineEvaluator.evaluate(pipeline, embargoed(null), selfId)).containsExactly(categoryId);
    }

    // The switch: true, false, and -- neither, as the property isn't set -- otherwise.
    @Test
    void aGroupsOtherwise_holdsWhenNoneOfItsConditionsDoes() {
        UUID embargoedCategory = UUID.randomUUID();
        UUID notEmbargoedCategory = UUID.randomUUID();
        UUID unknownCategory = UUID.randomUUID();
        Condition isTrue = new Condition(UUID.randomUUID(), null, new IsTruePredicate(null));
        Condition isFalse = new Condition(UUID.randomUUID(), null, new IsFalsePredicate(null));
        ConditionGroup embargo = new ConditionGroup(new StepToProperty(propertyId, false, new Self()), List.of(isTrue, isFalse), UUID.randomUUID());
        Pipeline pipeline = addsInChain(List.of(embargo), List.of(
                new AddCategories(UUID.randomUUID(), Gate.of(isTrue.id()), List.of(embargoedCategory)),
                new AddCategories(UUID.randomUUID(), Gate.of(isFalse.id()), List.of(notEmbargoedCategory)),
                new AddCategories(UUID.randomUUID(), Gate.of(embargo.otherwiseId()), List.of(unknownCategory))));

        assertThat(PipelineEvaluator.evaluate(pipeline, embargoed(true), selfId)).containsExactly(embargoedCategory);
        assertThat(PipelineEvaluator.evaluate(pipeline, embargoed(false), selfId)).containsExactly(notEmbargoedCategory);
        assertThat(PipelineEvaluator.evaluate(pipeline, embargoed(null), selfId)).containsExactly(unknownCategory);
    }
}
