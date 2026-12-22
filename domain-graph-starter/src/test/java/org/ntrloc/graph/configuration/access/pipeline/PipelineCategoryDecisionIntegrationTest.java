package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.access.lang.predicate.AddCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.Condition;
import org.ntrloc.graph.configuration.access.lang.predicate.End;
import org.ntrloc.graph.configuration.access.lang.predicate.Gate;
import org.ntrloc.graph.configuration.access.lang.predicate.LinkIsPresentPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Pipeline;
import org.ntrloc.graph.configuration.access.lang.predicate.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.predicate.Route;
import org.ntrloc.graph.configuration.access.lang.predicate.Self;
import org.ntrloc.graph.configuration.access.lang.predicate.Start;
import org.ntrloc.graph.configuration.access.lang.predicate.StepToLink;
import org.ntrloc.graph.configuration.access.lang.predicate.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.ManuallyAppliedCategory;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Proves the first evaluator slice (a property change on the item itself driving its own categories)
// is actually wired into LedgerRegisterCoordinatorImpl.prepare(), not just exercised in isolation
// by PipelineEvaluatorTest -- now reading through CategoryDecisionPipelineStore, the real (only)
// PipelineSource. Every test creates its own throwaway pipeline and deletes it in a finally block,
// same discipline CategoryAndGrantStoreIntegrationTest's rule tests used, since this suite's
// Postgres container and Spring context are shared across the whole run.
class PipelineCategoryDecisionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CategoryDecisionPipelineStore pipelineStore;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private RegisterStore registerStore;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private UserStore userStore;

    // ledger_entry.created_by/register_item.created_by (Part E) are NOT NULL FKs to
    // security_user.id -- every coordinator.prepare call below needs a real, backed actor.
    private UserStore.UserRecord actor;

    // DefaultPipelineInitializer auto-creates a no-op pipeline for every item type the moment it's
    // created, including fixture.productTypeId()/contributorTypeId() -- every test below assumes a
    // pristine, pipeline-less item type to create its own pipeline against (see
    // CoordinatorTestDomainInitializer's own comment on removeAutoCreatedPipelines).
    @BeforeEach
    void removeAutoCreatedPipelines() {
        fixture.removeAutoCreatedPipelines();
        actor = userStore.createUser("Pipeline Test Actor", "pmd-actor-" + UUID.randomUUID() + "@example.com", true);
    }

    private Pipeline colorEqualsPipeline(String matchValue, UUID categoryId) {
        Condition gate = new Condition(UUID.randomUUID(), new StepToProperty(fixture.colorPropertyId(), false, new Self()),
                new StringEqualsPredicate(null, matchValue));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(gate), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())),
                new Route(add.id(), List.of(end.id()))));
    }

    @Test
    void creatingAnItemWhosePropertyMatchesTheGate_appliesThePipelinesCategory() {
        UUID categoryId = categoryStore.createCategory("pmd-red-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
        UUID pipelineId = pipelineStore.createPipeline(fixture.productTypeId(),
                colorEqualsPipeline("red", categoryId), new PipelineLayout(Map.of(), Map.of())).id();

        try {
            UUID itemId = UUID.randomUUID();
            UUID txn = UUID.randomUUID();
            coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                    Map.of(fixture.colorPropertyId(), "red"), Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
            coordinator.commit(txn, UUID.randomUUID());

            assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);
        } finally {
            pipelineStore.deletePipeline(pipelineId);
        }
    }

    @Test
    void creatingAnItemWhosePropertyDoesNotMatchTheGate_appliesNoCategory() {
        UUID categoryId = categoryStore.createCategory("pmd-red-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
        UUID pipelineId = pipelineStore.createPipeline(fixture.productTypeId(),
                colorEqualsPipeline("red", categoryId), new PipelineLayout(Map.of(), Map.of())).id();

        try {
            UUID itemId = UUID.randomUUID();
            UUID txn = UUID.randomUUID();
            coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                    Map.of(fixture.colorPropertyId(), "blue"), Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
            coordinator.commit(txn, UUID.randomUUID());

            assertThat(registerStore.getCategoryIdsForItem(itemId)).doesNotContain(categoryId);
        } finally {
            pipelineStore.deletePipeline(pipelineId);
        }
    }

    @Test
    void updatingAnItemsPropertyToMatchTheGate_addsThePipelinesCategory() {
        UUID categoryId = categoryStore.createCategory("pmd-red-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
        UUID pipelineId = pipelineStore.createPipeline(fixture.productTypeId(),
                colorEqualsPipeline("red", categoryId), new PipelineLayout(Map.of(), Map.of())).id();

        try {
            UUID itemId = UUID.randomUUID();
            UUID createTxn = UUID.randomUUID();
            coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                    Map.of(fixture.colorPropertyId(), "blue"), Map.of(), Set.of())), createTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(createTxn, UUID.randomUUID());
            assertThat(registerStore.getCategoryIdsForItem(itemId)).doesNotContain(categoryId);

            UUID updateTxn = UUID.randomUUID();
            Map<UUID, Object> diff = new HashMap<>();
            diff.put(fixture.colorPropertyId(), "red");
            coordinator.prepare(List.of(new ItemUpdateEntry(itemId, diff, Map.of(), Set.of(), Set.of(), Set.of())), updateTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(updateTxn, UUID.randomUUID());

            assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);
        } finally {
            pipelineStore.deletePipeline(pipelineId);
        }
    }

    @Test
    void updatingAnItemsPropertyAwayFromTheGate_removesTheCategoryThePipelineHadApplied() {
        UUID categoryId = categoryStore.createCategory("pmd-red-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
        UUID pipelineId = pipelineStore.createPipeline(fixture.productTypeId(),
                colorEqualsPipeline("red", categoryId), new PipelineLayout(Map.of(), Map.of())).id();

        try {
            UUID itemId = UUID.randomUUID();
            UUID createTxn = UUID.randomUUID();
            coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                    Map.of(fixture.colorPropertyId(), "red"), Map.of(), Set.of())), createTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(createTxn, UUID.randomUUID());
            assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);

            UUID updateTxn = UUID.randomUUID();
            Map<UUID, Object> diff = new HashMap<>();
            diff.put(fixture.colorPropertyId(), "blue");
            coordinator.prepare(List.of(new ItemUpdateEntry(itemId, diff, Map.of(), Set.of(), Set.of(), Set.of())), updateTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(updateTxn, UUID.randomUUID());

            assertThat(registerStore.getCategoryIdsForItem(itemId)).doesNotContain(categoryId);
        } finally {
            pipelineStore.deletePipeline(pipelineId);
        }
    }

    @Test
    void aManuallyAppliedCategory_survivesAPipelineReEvaluationThatWouldOtherwiseDropIt() {
        UUID categoryId = categoryStore.createCategory("pmd-red-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
        UUID pipelineId = pipelineStore.createPipeline(fixture.productTypeId(),
                colorEqualsPipeline("red", categoryId), new PipelineLayout(Map.of(), Map.of())).id();

        try {
            UUID itemId = UUID.randomUUID();
            UUID createTxn = UUID.randomUUID();
            coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                    Map.of(fixture.colorPropertyId(), "blue"), Map.of(), Set.of())), createTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(createTxn, UUID.randomUUID());

            UUID manualTxn = UUID.randomUUID();
            coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(), Set.of(),
                    Set.of(new ManuallyAppliedCategory(categoryId, actor.id(), "pinned by hand")), Set.of())), manualTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(manualTxn, UUID.randomUUID());
            assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);

            // This update DOES touch color -- it's a change the pipeline watches, so it genuinely
            // re-evaluates (color is still "blue", still doesn't match "red"). The category still
            // doesn't survive because the pipeline wants it: replayCurrentPipelineAttribution sees
            // a ManuallyAppliedCategory, not a PipelineAppliedCategory, so there's nothing for this
            // pipeline to remove regardless of what it decides.
            UUID unrelatedTxn = UUID.randomUUID();
            Map<UUID, Object> diff = new HashMap<>();
            diff.put(fixture.colorPropertyId(), "green");
            coordinator.prepare(List.of(new ItemUpdateEntry(itemId, diff, Map.of(), Set.of(), Set.of(), Set.of())), unrelatedTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(unrelatedTxn, UUID.randomUUID());

            assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);
        } finally {
            pipelineStore.deletePipeline(pipelineId);
        }
    }

    // A "tripwire" pipeline: its gate's Context is a StepToLink, which ContextResolver doesn't
    // support yet and throws UnsupportedOperationException for -- so if PipelineCategoryDecisionService
    // ever actually evaluates this pipeline, prepare() throws. WatchDerivation records its watched
    // fact as the link perspective id (not any property), so it's a decisive way to prove "this
    // pipeline was never even invoked" from outside: no exception means it was correctly skipped,
    // not just that it happened to decide nothing.
    private Pipeline tripwirePipeline(UUID categoryId) {
        Condition gate = new Condition(UUID.randomUUID(), new StepToLink(fixture.productPerspectiveId(), false, new Self()),
                new LinkIsPresentPredicate(null));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(gate), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())),
                new Route(add.id(), List.of(end.id()))));
    }

    // Bound to a *different* item type than the color pipeline below -- an item type has at most one
    // pipeline (see CategoryDecisionPipelineStore's own comment), so two pipelines can no longer
    // coexist on the same type the way this test originally proved fact-level discrimination. Type
    // scoping is a hard SQL filter either way (pipelinesWatching's own WHERE item_type_id = ...), so
    // this still decisively proves a mutation to one item type never reaches another type's pipeline
    // -- it just does it across types now instead of within one.
    @Test
    void aPipelineWatchingTheChangedPropertyRuns_whileAPipelineOnAnotherItemTypeIsNeverEvaluated() {
        UUID colorCategoryId = categoryStore.createCategory("pmd-color-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
        UUID tripwireCategoryId = categoryStore.createCategory("pmd-tripwire-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.contributorTypeId()).id();
        UUID colorPipelineId = pipelineStore.createPipeline(fixture.productTypeId(),
                colorEqualsPipeline("red", colorCategoryId), new PipelineLayout(Map.of(), Map.of())).id();
        UUID tripwirePipelineId = pipelineStore.createPipeline(fixture.contributorTypeId(),
                tripwirePipeline(tripwireCategoryId), new PipelineLayout(Map.of(), Map.of())).id();

        try {
            UUID itemId = UUID.randomUUID();
            UUID createTxn = UUID.randomUUID();
            // A product item, not a contributor -- if the tripwire pipeline were (incorrectly)
            // evaluated here, this throws and the test fails outright, not just with a wrong
            // assertion.
            coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                    Map.of(fixture.colorPropertyId(), "blue"), Map.of(), Set.of())), createTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(createTxn, UUID.randomUUID());
            assertThat(registerStore.getCategoryIdsForItem(itemId)).doesNotContain(colorCategoryId, tripwireCategoryId);

            // Updating color -- a fact the color pipeline watches -- runs it and applies its
            // category, while the tripwire pipeline (bound to a different item type entirely) is
            // still never evaluated.
            UUID updateTxn = UUID.randomUUID();
            Map<UUID, Object> diff = new HashMap<>();
            diff.put(fixture.colorPropertyId(), "red");
            coordinator.prepare(List.of(new ItemUpdateEntry(itemId, diff, Map.of(), Set.of(), Set.of(), Set.of())), updateTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(updateTxn, UUID.randomUUID());

            assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(colorCategoryId).doesNotContain(tripwireCategoryId);
        } finally {
            pipelineStore.deletePipeline(colorPipelineId);
            pipelineStore.deletePipeline(tripwirePipelineId);
        }
    }

    // No gate anywhere -- zero signal blocks, so WatchDerivation gives it exactly one watch,
    // WatchDerivation.ITEM_CREATED, rather than nothing.
    private Pipeline unconditionalPipeline(UUID categoryId) {
        AddCategories add = new AddCategories(UUID.randomUUID(), null, List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())),
                new Route(add.id(), List.of(end.id()))));
    }

    @Test
    void creatingAnItem_appliesAnUnconditionalPipelinesCategoryEvenThoughNothingWasSetThatItWatches() {
        UUID categoryId = categoryStore.createCategory("pmd-unconditional-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
        UUID pipelineId = pipelineStore.createPipeline(fixture.productTypeId(),
                unconditionalPipeline(categoryId), new PipelineLayout(Map.of(), Map.of())).id();

        try {
            UUID itemId = UUID.randomUUID();
            UUID txn = UUID.randomUUID();
            // No properties at all -- an unconditional pipeline has nothing to gate on, so its only
            // possible trigger is the creation itself, not any particular property being set.
            coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                    Map.of(), Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
            coordinator.commit(txn, UUID.randomUUID());

            assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);
        } finally {
            pipelineStore.deletePipeline(pipelineId);
        }
    }

    @Test
    void anUnconditionalPipelinesCategory_survivesAnUnrelatedUpdateWithoutBeingReEvaluated() {
        UUID categoryId = categoryStore.createCategory("pmd-unconditional-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
        UUID pipelineId = pipelineStore.createPipeline(fixture.productTypeId(),
                unconditionalPipeline(categoryId), new PipelineLayout(Map.of(), Map.of())).id();

        try {
            UUID itemId = UUID.randomUUID();
            UUID createTxn = UUID.randomUUID();
            coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                    Map.of(), Map.of(), Set.of())), createTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(createTxn, UUID.randomUUID());
            assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);

            // An unrelated property update -- changedFacts(ItemUpdateEntry) never includes
            // ITEM_CREATED, so this pipeline (which only watches that sentinel) isn't even fetched
            // here. The category simply remains from the create.
            UUID updateTxn = UUID.randomUUID();
            Map<UUID, Object> diff = new HashMap<>();
            diff.put(fixture.colorPropertyId(), "red");
            coordinator.prepare(List.of(new ItemUpdateEntry(itemId, diff, Map.of(), Set.of(), Set.of(), Set.of())), updateTxn, actor.id(), OffsetDateTime.now());
            coordinator.commit(updateTxn, UUID.randomUUID());

            assertThat(registerStore.getCategoryIdsForItem(itemId)).contains(categoryId);
        } finally {
            pipelineStore.deletePipeline(pipelineId);
        }
    }

    @Test
    void withNoPipelineRegisteredForTheItemType_mutationsAreUnaffected() {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                Map.of(fixture.colorPropertyId(), "red"), Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        assertThat(registerStore.getCategoryIdsForItem(itemId)).isEmpty();
    }
}
