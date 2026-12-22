package org.ntrloc.graph.configuration.access.pipeline;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.access.lang.predicate.AddCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.Condition;
import org.ntrloc.graph.configuration.access.lang.predicate.End;
import org.ntrloc.graph.configuration.access.lang.predicate.Filter;
import org.ntrloc.graph.configuration.access.lang.predicate.Gate;
import org.ntrloc.graph.configuration.access.lang.predicate.IsTruePredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Pipeline;
import org.ntrloc.graph.configuration.access.lang.predicate.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.predicate.Quantity;
import org.ntrloc.graph.configuration.access.lang.predicate.RemoveCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.Route;
import org.ntrloc.graph.configuration.access.lang.predicate.Self;
import org.ntrloc.graph.configuration.access.lang.predicate.Start;
import org.ntrloc.graph.configuration.access.lang.predicate.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.TotalityPredicate;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Proves the JSONB round trip itself -- a pipeline exercising every structural shape the model
// offers (a TotalityPredicate over two value predicates, AddCategories/RemoveCategories/Filter, multi-step
// routing) has to come back bit-for-bit equal, not just "close enough", since prepare()'s evaluation
// depends on exact ids surviving the trip (a gate/signal UUID that silently changed would resolve to
// nothing and throw).
class CategoryDecisionPipelineStoreIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private CategoryDecisionPipelineStore store;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    // DefaultPipelineInitializer auto-creates a no-op pipeline for every item type the moment it's
    // created, including fixture.productTypeId() -- every test below assumes a pristine, pipeline-
    // less item type to create its own pipeline against (see CoordinatorTestDomainInitializer's own
    // comment on removeAutoCreatedPipelines).
    @BeforeEach
    void removeAutoCreatedPipelines() {
        fixture.removeAutoCreatedPipelines();
    }

    private Pipeline buildStructurallyRichPipeline() {
        var colorIsRed = new StringEqualsPredicate(new StepToProperty(fixture.colorPropertyId(), false, new Self()), "red");
        var nameIsSet = new IsTruePredicate(new StepToProperty(fixture.namePropertyId(), false, new Self()));
        Condition either = new Condition(UUID.randomUUID(), null, new TotalityPredicate(null, Quantity.ANY, List.of(colorIsRed, nameIsSet)));
        Condition colorGate = new Condition(UUID.randomUUID(), null, colorIsRed);

        UUID categoryA = UUID.randomUUID();
        UUID categoryB = UUID.randomUUID();
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(either.id()), List.of(categoryA, categoryB));
        RemoveCategories remove = new RemoveCategories(UUID.randomUUID(), null, List.of(categoryB));
        Filter filter = new Filter(UUID.randomUUID(), Gate.of(colorGate.id()));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());

        return new Pipeline(UUID.randomUUID(), List.of(either, colorGate), List.of(add, remove, filter), start, end, List.of(
                new Route(start.id(), List.of(add.id())),
                new Route(add.id(), List.of(remove.id())),
                new Route(remove.id(), List.of(filter.id())),
                new Route(filter.id(), List.of(end.id()))));
    }

    @Test
    void createPipeline_roundTripsTheFullGraphStructureThroughJsonb() {
        Pipeline original = buildStructurallyRichPipeline();
        var created = store.createPipeline(fixture.productTypeId(), original, new PipelineLayout(Map.of(), Map.of()));

        try {
            assertThat(created.pipeline()).isEqualTo(original);
            Pipeline reloaded = store.findById(created.id()).orElseThrow().pipeline();
            assertThat(reloaded).isEqualTo(original);
        } finally {
            store.deletePipeline(created.id());
        }
    }

    @Test
    void pipelinesWatching_matchesOnAnyWatchedFactForTheRightItemType() {
        // buildStructurallyRichPipeline watches both colorPropertyId (colorIsRed) and
        // namePropertyId (nameIsSet) -- either one changing is independently a reason to run it.
        Pipeline pipeline = buildStructurallyRichPipeline();
        var created = store.createPipeline(fixture.productTypeId(), pipeline, new PipelineLayout(Map.of(), Map.of()));

        try {
            assertThat(store.pipelinesWatching(fixture.productTypeId(), Set.of(fixture.colorPropertyId())))
                    .contains(pipeline);
            assertThat(store.pipelinesWatching(fixture.productTypeId(), Set.of(fixture.namePropertyId())))
                    .contains(pipeline);
        } finally {
            store.deletePipeline(created.id());
        }
    }

    @Test
    void pipelinesWatching_excludesAPipelineThatDoesNotWatchAnyOfTheChangedFacts() {
        Pipeline pipeline = buildStructurallyRichPipeline();
        var created = store.createPipeline(fixture.productTypeId(), pipeline, new PipelineLayout(Map.of(), Map.of()));

        try {
            assertThat(store.pipelinesWatching(fixture.productTypeId(), Set.of(fixture.dimensionsWidthPropertyId())))
                    .doesNotContain(pipeline);
        } finally {
            store.deletePipeline(created.id());
        }
    }

    @Test
    void pipelinesWatching_excludesAPipelineBoundToADifferentItemType() {
        Pipeline pipeline = buildStructurallyRichPipeline();
        var created = store.createPipeline(fixture.productTypeId(), pipeline, new PipelineLayout(Map.of(), Map.of()));

        try {
            assertThat(store.pipelinesWatching(fixture.contributorTypeId(), Set.of(fixture.colorPropertyId())))
                    .doesNotContain(pipeline);
        } finally {
            store.deletePipeline(created.id());
        }
    }

    @Test
    void updatePipeline_replacesTheWatchSetToMatchTheNewGraph() {
        // Starts watching only colorPropertyId; updated to a pipeline watching only
        // namePropertyId instead -- the old watch row must be gone, not just the new one added.
        UUID categoryId = UUID.randomUUID();
        Condition colorGate = new Condition(UUID.randomUUID(), new StepToProperty(fixture.colorPropertyId(), false, new Self()),
                new StringEqualsPredicate(null, "red"));
        AddCategories colorAdd = new AddCategories(UUID.randomUUID(), Gate.of(colorGate.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline colorPipeline = new Pipeline(UUID.randomUUID(), List.of(colorGate), List.of(colorAdd), start, end, List.of(
                new Route(start.id(), List.of(colorAdd.id())),
                new Route(colorAdd.id(), List.of(end.id()))));

        var created = store.createPipeline(fixture.productTypeId(), colorPipeline, new PipelineLayout(Map.of(), Map.of()));
        try {
            assertThat(store.pipelinesWatching(fixture.productTypeId(), Set.of(fixture.colorPropertyId())))
                    .contains(colorPipeline);

            Condition nameGate = new Condition(UUID.randomUUID(), new StepToProperty(fixture.namePropertyId(), false, new Self()),
                    new StringEqualsPredicate(null, "Widget"));
            AddCategories nameAdd = new AddCategories(UUID.randomUUID(), Gate.of(nameGate.id()), List.of(categoryId));
            Pipeline namePipeline = new Pipeline(colorPipeline.id(), List.of(nameGate), List.of(nameAdd), start, end, List.of(
                    new Route(start.id(), List.of(nameAdd.id())),
                    new Route(nameAdd.id(), List.of(end.id()))));
            store.updatePipeline(created.id(), namePipeline, new PipelineLayout(Map.of(), Map.of()));

            assertThat(store.pipelinesWatching(fixture.productTypeId(), Set.of(fixture.colorPropertyId())))
                    .isEmpty();
            assertThat(store.pipelinesWatching(fixture.productTypeId(), Set.of(fixture.namePropertyId())))
                    .contains(namePipeline);
        } finally {
            store.deletePipeline(created.id());
        }
    }

    @Test
    void deletePipeline_removesIt() {
        Pipeline pipeline = buildStructurallyRichPipeline();
        var created = store.createPipeline(fixture.productTypeId(), pipeline, new PipelineLayout(Map.of(), Map.of()));

        store.deletePipeline(created.id());

        assertThat(store.findById(created.id())).isEmpty();
    }

    @Test
    void findByItemTypeId_returnsThePipelineBoundToThatType() {
        Pipeline pipeline = buildStructurallyRichPipeline();
        var created = store.createPipeline(fixture.productTypeId(), pipeline, new PipelineLayout(Map.of(), Map.of()));

        try {
            assertThat(store.findByItemTypeId(fixture.productTypeId())).contains(created);
            assertThat(store.findByItemTypeId(fixture.contributorTypeId())).isEmpty();
        } finally {
            store.deletePipeline(created.id());
        }
    }

    // One pipeline per item type, enforced by a unique index (see the baseline migration), not just
    // a convention a caller could accidentally violate.
    @Test
    void createPipeline_rejectsASecondPipelineForAnItemTypeThatAlreadyHasOne() {
        Pipeline pipeline = buildStructurallyRichPipeline();
        var created = store.createPipeline(fixture.productTypeId(), pipeline, new PipelineLayout(Map.of(), Map.of()));

        try {
            assertThatThrownBy(() -> store.createPipeline(fixture.productTypeId(), buildStructurallyRichPipeline(), new PipelineLayout(Map.of(), Map.of())))
                    .isInstanceOf(DuplicateKeyException.class);
        } finally {
            store.deletePipeline(created.id());
        }
    }
}
