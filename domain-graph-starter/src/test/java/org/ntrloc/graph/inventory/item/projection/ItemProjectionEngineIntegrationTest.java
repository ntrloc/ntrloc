/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.DateRangeFacetFilter;
import org.ntrloc.graph.inventory.item.projection.lang.FacetBucket;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectionResult;
import org.ntrloc.graph.inventory.item.projection.lang.RangeFacetFilter;
import org.ntrloc.graph.inventory.item.projection.lang.TermsFacetFilter;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine.RenderOptions;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeleteItemDefinitionMutation;
import org.ntrloc.graph.inventory.lang.AndPredicate;
import org.ntrloc.graph.inventory.lang.NotPredicate;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.OrPredicate;
import org.ntrloc.graph.inventory.lang.Predicate;
import org.ntrloc.graph.inventory.lang.PropertyExistencePredicate;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.ntrloc.graph.inventory.lang.StateValuePredicate;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.runtime.startup.DomainInitializer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * ItemProjectionEngine's read side: predicates, facets, sorting and paging, links, states, and keeping tables in step
 * with the schema. Writes are other tests'; states are set straight through the coordinator.
 */
class ItemProjectionEngineIntegrationTest extends AbstractIntegrationTest {

    private static final String BOOK_TYPE = "RegisterProjectionTestBook";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired

    private ItemProjectionEngine projectionEngine;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private RegisterProjectionTestDomainInitializer fixture;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private UserStore userStore;

    // ledger_entry.created_by/register_item.created_by are NOT NULL FKs to
    // security_user.id -- setState's/the raw ItemCreateEntry tests' direct coordinator.prepare
    // calls need a real, backed actor (the webTestClient-driven mutations above go through the
    // real authenticated "root" user instead, already backed, untouched here).
    private UUID actor;

    /**
     * This test's own value of testCategory, put on every book it makes and added to every query, so tests never see
     * each other's rows.
     */
    private String category;

    @BeforeEach
    void authenticateAsRootAndGenerateUniqueCategory() {
        // Same "root" as MutationControllerIntegrationTest -- see that class's own comment.
        webTestClient = webTestClient.mutate().defaultHeader(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).build();
        category = UUID.randomUUID().toString();
        actor = userStore.createUser("Projection Test Actor", "rpmp-actor-" + UUID.randomUUID() + "@example.com", true).id();
    }

    private UUID createBook(String title, Integer pageCount, Boolean inStock, String genre) {
        return createBook(title, pageCount, inStock, genre, null, null);
    }

    // dimensionsWidthCm/packagingWidthCm feed the two OBJECT properties the fixture defines
    // (RegisterProjectionTestDomainInitializer's own comment on why there are two, sharing a leaf
    // name) -- exists so dot-path predicate/sort tests can create books distinguishable only by a
    // nested value, without every other test having to pass two extra nulls through createBook.
    private UUID createBook(String title, Integer pageCount, Boolean inStock, String genre,
                             Integer dimensionsWidthCm, Integer packagingWidthCm) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("testCategory", category);
        if (title != null) properties.put("title", title);
        if (pageCount != null) properties.put("pageCount", pageCount);
        if (inStock != null) properties.put("inStock", inStock);
        if (genre != null) properties.put("genre", genre);
        if (dimensionsWidthCm != null) properties.put("dimensions", Map.of("widthCm", dimensionsWidthCm));
        if (packagingWidthCm != null) properties.put("packaging", Map.of("widthCm", packagingWidthCm));

        MutationResponse response = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemCreateMutation(null, BOOK_TYPE, properties)), List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();
        return response.items().get(0).itemId();
    }

    /** A book with dimensions.material set: the fixture's one nested facetable property. */
    private UUID createBookWithDimensionsMaterial(String title, String material) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("testCategory", category);
        properties.put("title", title);
        properties.put("dimensions", Map.of("material", material));

        MutationResponse response = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemCreateMutation(null, BOOK_TYPE, properties)), List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();
        return response.items().get(0).itemId();
    }

    // condition's controlled list carries real, distinct labels (NEW -> "Brand New", USED ->
    // "Pre-Owned") -- the one fixture property where rule (4)'s {value,label} wrapping is actually
    // observable, as opposed to genre/dimensions.material where label == value makes the wrapped
    // and unwrapped shapes look deceptively similar at a glance.
    private UUID createBookWithCondition(String title, String condition) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("testCategory", category);
        properties.put("title", title);
        properties.put("condition", condition);

        MutationResponse response = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemCreateMutation(null, BOOK_TYPE, properties)), List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();
        return response.items().get(0).itemId();
    }

    /**
     * format's controlled list carries no labels at all -- confirms rule (4)'s other half: a controlled-list-backed
     * property whose list has no labels still projects/facets as a bare scalar, same as an unconstrained property
     * always has.
     */
    private UUID createBookWithFormat(String title, String format) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("testCategory", category);
        properties.put("title", title);
        properties.put("format", format);

        MutationResponse response = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemCreateMutation(null, BOOK_TYPE, properties)), List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();
        return response.items().get(0).itemId();
    }

    // Moves an item to a named state by staging an ItemUpdateEntry with only its stateChanges facet
    // through the coordinator -- exactly what the retired EntityManager.setItemState stub did
    // internally. The real transition entry points are covered by StateMachineExecutionIntegrationTest;
    // these projection/facet tests only need a recorded current state, not START-pseudostate wiring.
    private void setState(UUID itemId, String machineName, String stateName) {
        UUID smId = schemaService.resolveStateMachineId(fixture.bookTypeId(), machineName);
        UUID stateId = schemaService.resolveStateId(smId, stateName);
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(smId, stateId), Set.of(), Set.of(), Set.of())), txn, actor, OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    private ProjectedItemsAndFacets project(CollectionProjectionSpec spec) {
        Predicate scopedToThisTest = new PropertyValuePredicate("testCategory", Operator.EQUALS, category);
        Predicate combinedFilter = spec.filter() == null
                ? scopedToThisTest
                : new AndPredicate(List.of(scopedToThisTest, spec.filter()));
        var scopedSpec = new CollectionProjectionSpec(spec.itemTypeName(), spec.traitName(), spec.sortField(), spec.sortDirection(),
                combinedFilter, spec.facets(), spec.facetFilters(), spec.stateMachineFacets(), spec.offset(), spec.limit(), spec.links(),
                spec.properties(), spec.includePermissions(), spec.includeStates());
        var result = projectionEngine.project(fixture.bookTypeId(), scopedSpec);
        return new ProjectedItemsAndFacets(result);
    }

    /**
     * Thin wrapper purely so assertions below can say `.titles()` instead of repeating the same "extract title property
     * from every returned item" stream everywhere.
     */
    private record ProjectedItemsAndFacets(ProjectionResult result) {
        List<String> titles() {
            return result.items().stream().map(i -> (String) i.properties().get("title")).toList();
        }
    }

    // --- Predicate translation ---

    @Test
    void propertyValuePredicate_equals_matchesOnlyTheExactValue() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyValuePredicate("title", Operator.EQUALS, "Dune"));

        assertThat(project(spec).titles()).containsExactly("Dune");
    }

    @Test
    void propertyValuePredicate_notEquals_excludesTheGivenValue() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, "title", "ASC",
                new PropertyValuePredicate("title", Operator.NOT_EQUALS, "Dune"));

        assertThat(project(spec).titles()).containsExactly("Foundation");
    }

    @Test
    void propertyValuePredicate_like_isCaseInsensitiveSubstringMatch() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyValuePredicate("title", Operator.LIKE, "%dun%"));

        assertThat(project(spec).titles()).containsExactly("Dune");
    }

    @Test
    void propertyValuePredicate_comparisonOperators_onNumericProperty() {
        // Values of the same length, so text and numeric order agree: this tests operators, not ordering.
        createBook("Short", 300, true, "Fiction");
        createBook("Medium", 400, true, "Fiction");
        createBook("Long", 500, true, "Fiction");

        assertThat(project(new CollectionProjectionSpec(BOOK_TYPE, "title", "ASC",
                new PropertyValuePredicate("pageCount", Operator.GREATER_THAN, "400"))).titles())
                .containsExactly("Long");

        assertThat(project(new CollectionProjectionSpec(BOOK_TYPE, "title", "ASC",
                new PropertyValuePredicate("pageCount", Operator.GREATER_THAN_OR_EQUAL, "400"))).titles())
                .containsExactly("Long", "Medium");

        assertThat(project(new CollectionProjectionSpec(BOOK_TYPE, "title", "ASC",
                new PropertyValuePredicate("pageCount", Operator.LESS_THAN, "400"))).titles())
                .containsExactly("Short");

        assertThat(project(new CollectionProjectionSpec(BOOK_TYPE, "title", "ASC",
                new PropertyValuePredicate("pageCount", Operator.LESS_THAN_OR_EQUAL, "400"))).titles())
                .containsExactly("Medium", "Short");
    }

    @Test
    void andPredicate_requiresAllChildrenToMatch() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Dune Messiah", 300, false, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new AndPredicate(List.of(
                        new PropertyValuePredicate("title", Operator.LIKE, "%dune%"),
                        new PropertyValuePredicate("inStock", Operator.EQUALS, "true"))));

        assertThat(project(spec).titles()).containsExactly("Dune");
    }

    @Test
    void orPredicate_matchesIfEitherChildMatches() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Reference");
        createBook("Neuromancer", 300, true, "Reference");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, "title", "ASC",
                new OrPredicate(List.of(
                        new PropertyValuePredicate("title", Operator.EQUALS, "Dune"),
                        new PropertyValuePredicate("title", Operator.EQUALS, "Foundation"))));

        assertThat(project(spec).titles()).containsExactly("Dune", "Foundation");
    }

    @Test
    void notPredicate_invertsTheChildMatch() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Reference");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new NotPredicate(new PropertyValuePredicate("title", Operator.EQUALS, "Dune")));

        assertThat(project(spec).titles()).containsExactly("Foundation");
    }

    @Test
    void propertyExistencePredicate_matchesOnlyItemsWhereThePropertyWasSet() {
        createBook("Dune", 400, true, "Fiction");
        createBook(null, 100, true, "Fiction"); // no title at all -- the point of this test

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyExistencePredicate("title"));

        assertThat(project(spec).titles()).containsExactly("Dune");
    }

    @Test
    void stateValuePredicate_matchesItemsCurrentlyInThatState() {
        UUID outOfStockBook = createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");
        setState(outOfStockBook, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new StateValuePredicate(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                        RegisterProjectionTestDomainInitializer.OUT_OF_STOCK));

        assertThat(project(spec).titles()).containsExactly("Dune");
    }

    @Test
    void predicateOnUnknownProperty_throwsIllegalArgumentException() {
        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyValuePredicate("noSuchProperty", Operator.EQUALS, "x"));

        assertThatThrownBy(() -> project(spec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("noSuchProperty");
    }

    // --- Dot-path resolution into OBJECT properties ---

    @Test
    void propertyValuePredicate_dotPath_filtersOnANestedObjectLeaf() {
        createBook("Dune", 400, true, "Fiction", 20, null);
        createBook("Foundation", 300, true, "Fiction", 15, null);

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyValuePredicate("dimensions.widthCm", Operator.EQUALS, "20"));

        assertThat(project(spec).titles()).containsExactly("Dune");
    }

    @Test
    void propertyValuePredicate_dotPath_distinguishesSameLeafNameUnderDifferentObjectProperties() {
        // Both books set widthCm to 20 under "dimensions"; only "Dune" also sets it under "packaging" -- if the two
        // same-named leaves ever collided (resolved to the same stored id), this would either match both books or
        // throw, not select exactly one.
        createBook("Dune", 400, true, "Fiction", 20, 5);
        createBook("Foundation", 300, true, "Fiction", 20, null);

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyValuePredicate("packaging.widthCm", Operator.EQUALS, "5"));

        assertThat(project(spec).titles()).containsExactly("Dune");
    }

    @Test
    void propertyExistencePredicate_dotPath_matchesOnlyItemsWhereTheNestedLeafWasSet() {
        createBook("Dune", 400, true, "Fiction", 20, null);
        createBook("Foundation", 300, true, "Fiction", null, null);

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyExistencePredicate("dimensions.widthCm"));

        assertThat(project(spec).titles()).containsExactly("Dune");
    }

    @Test
    void sortField_dotPath_sortsOnTheNestedLeaf() {
        createBook("Dune", 400, true, "Fiction", 30, null);
        createBook("Foundation", 300, true, "Fiction", 10, null);
        createBook("Neuromancer", 300, true, "Fiction", 20, null);

        var spec = new CollectionProjectionSpec(BOOK_TYPE, "dimensions.widthCm", "ASC");

        assertThat(project(spec).titles()).containsExactly("Foundation", "Neuromancer", "Dune");
    }

    @Test
    void predicateOnUnknownNestedProperty_throwsIllegalArgumentExceptionNamingTheFullPath() {
        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyValuePredicate("dimensions.noSuchLeaf", Operator.EQUALS, "x"));

        assertThatThrownBy(() -> project(spec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dimensions.noSuchLeaf");
    }

    @Test
    void predicateOnPathThroughANonObjectProperty_throwsIllegalArgumentException() {
        // "title" is a plain STRING, not an OBJECT -- "title.anything" has nowhere to descend into.
        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyValuePredicate("title.anything", Operator.EQUALS, "x"));

        assertThatThrownBy(() -> project(spec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("title.anything");
    }

    @Test
    void predicateOnAnObjectPropertyItself_throwsIllegalArgumentException() {
        // "dimensions" alone names a container, not a leaf value -- there's no single stored value to compare against.
        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new PropertyValuePredicate("dimensions", Operator.EQUALS, "x"));

        assertThatThrownBy(() -> project(spec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dimensions");
    }

    @Test
    void stateValuePredicateOnUnknownStateMachineOrState_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> project(new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new StateValuePredicate("NoSuchMachine", "Available"))))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> project(new CollectionProjectionSpec(BOOK_TYPE, null, null,
                new StateValuePredicate(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE, "NoSuchState"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // --- Faceting ---

    @Test
    void termsFacet_onBooleanProperty_countsEachDistinctValue() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");
        createBook("Neuromancer", 300, false, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                List.of("inStock"), null, null, null, null);

        Map<String, List<FacetBucket>> facets = project(spec).result().facets();
        assertThat(facets.get("inStock"))
                .extracting(FacetBucket::value, FacetBucket::count)
                .containsExactlyInAnyOrder(
                        tuple("true", 2L),
                        tuple("false", 1L));
    }

    @Test
    void termsFacet_onControlledListBackedStringProperty_countsEachDistinctValue() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Neuromancer", 300, true, "Fiction");
        createBook("The Pragmatic Programmer", 300, true, "Reference");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                List.of("genre"), null, null, null, null);

        Map<String, List<FacetBucket>> facets = project(spec).result().facets();
        assertThat(facets.get("genre"))
                .extracting(FacetBucket::value, FacetBucket::count)
                .containsExactlyInAnyOrder(
                        tuple("Fiction", 2L),
                        tuple("Reference", 1L));
    }

    @Test
    void termsFacet_onControlledListBackedProperty_withDistinctLabels_resolvesTheLabel() {
        createBookWithCondition("Dune", "NEW");
        createBookWithCondition("Foundation", "NEW");
        createBookWithCondition("Neuromancer", "USED");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                List.of("condition"), null, null, null, null);

        Map<String, List<FacetBucket>> facets = project(spec).result().facets();
        assertThat(facets.get("condition"))
                .extracting(FacetBucket::value, FacetBucket::label, FacetBucket::count)
                .containsExactlyInAnyOrder(
                        tuple("NEW", "Brand New", 2L),
                        tuple("USED", "Pre-Owned", 1L));
    }

    @Test
    void termsFacet_onControlledListBackedProperty_withNoLabelsAtAll_labelFallsBackToValue() {
        createBookWithFormat("Dune", "Hardback");
        createBookWithFormat("Foundation", "Ebook");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                List.of("format"), null, null, null, null);

        Map<String, List<FacetBucket>> facets = project(spec).result().facets();
        assertThat(facets.get("format"))
                .extracting(FacetBucket::value, FacetBucket::label, FacetBucket::count)
                .containsExactlyInAnyOrder(
                        tuple("Hardback", "Hardback", 1L),
                        tuple("Ebook", "Ebook", 1L));
    }

    @Test
    void termsFacet_onAPropertyThatIsntFacetable_isRefused() {
        createBook("Dune", 400, true, "Fiction");

        // title is a plain string: counting it would mean a bucket for every distinct title.
        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                List.of("title"), null, null, null, null);

        assertThatThrownBy(() -> project(spec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Not a facetable property: title");
    }

    @Test
    void requestedFacetsAsEmptyList_autoPopulatesFromEveryFacetableProperty() {
        createBook("Dune", 400, true, "Fiction");

        // No facets asked for: every facetable property, the nested dimensions.material included.
        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                List.of(), null, null, null, null);

        assertThat(project(spec).result().facets().keySet())
                .containsExactlyInAnyOrder("inStock", "genre", "condition", "format", "dimensions.material");
    }

    @Test
    void termsFacet_onNestedControlledListBackedProperty_countsEachDistinctValue() {
        createBookWithDimensionsMaterial("Dune", "Hardcover");
        createBookWithDimensionsMaterial("Foundation", "Hardcover");
        createBookWithDimensionsMaterial("Neuromancer", "Paperback");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                List.of("dimensions.material"), null, null, null, null);

        Map<String, List<FacetBucket>> facets = project(spec).result().facets();
        assertThat(facets.get("dimensions.material"))
                .extracting(FacetBucket::value, FacetBucket::count)
                .containsExactlyInAnyOrder(
                        tuple("Hardcover", 2L),
                        tuple("Paperback", 1L));
    }

    @Test
    void facetFilter_withTermsValues_narrowsFacetedCountButLeavesTotalCountAlone() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");
        createBook("The Pragmatic Programmer", 300, true, "Reference");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                null, List.of(new TermsFacetFilter("genre", List.of("Reference"), false)), null, null, null);

        var result = project(spec).result();
        assertThat(result.totalCount()).isEqualTo(3);
        assertThat(result.facetedCount()).isEqualTo(1);
        assertThat(project(spec).titles()).containsExactly("The Pragmatic Programmer");
    }

    @Test
    void facetFilter_includeNull_matchesItemsMissingThatProperty() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Untitled Draft", 100, true, null);

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                null, List.of(new TermsFacetFilter("genre", List.of(), true)), null, null, null);

        assertThat(project(spec).titles()).containsExactly("Untitled Draft");
    }

    @Test
    void facetIsDisjunctive_ownFilterDoesNotNarrowItsOwnBucketCounts() {
        // "Disjunctive" facets: a facet's own bucket counts are computed ignoring that facet's own
        // active filter (so a user can still see how many books there'd be in Fiction after
        // switching away from Reference) -- otherwise picking any filter value would instantly
        // collapse that same facet down to one bucket.
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");
        createBook("The Pragmatic Programmer", 300, true, "Reference");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                List.of("genre"), List.of(new TermsFacetFilter("genre", List.of("Reference"), false)), null, null, null);

        Map<String, List<FacetBucket>> facets = project(spec).result().facets();
        assertThat(facets.get("genre"))
                .extracting(FacetBucket::value, FacetBucket::count)
                .containsExactlyInAnyOrder(
                        tuple("Fiction", 2L),
                        tuple("Reference", 1L));
    }

    @Test
    void stateMachineFacet_countsItemsByCurrentState() {
        // Creating an item never assigns it a state automatically -- so both items need an explicit setState call to
        // have a recorded state at all, even the one meant to represent "Available".
        UUID available = createBook("Dune", 400, true, "Fiction");
        UUID outOfStock = createBook("Foundation", 300, true, "Fiction");
        setState(available, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                RegisterProjectionTestDomainInitializer.AVAILABLE);
        setState(outOfStock, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                null, null, List.of(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE), null, null);

        Map<String, List<FacetBucket>> stateFacets = project(spec).result().stateMachineFacets();
        assertThat(stateFacets.get(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE))
                .extracting(FacetBucket::label, FacetBucket::count)
                .containsExactlyInAnyOrder(
                        tuple(RegisterProjectionTestDomainInitializer.AVAILABLE, 1L),
                        tuple(RegisterProjectionTestDomainInitializer.OUT_OF_STOCK, 1L));
    }

    @Test
    void stateMachineFacet_ordersBucketsByWorkflowPositionNotCount() {
        // A type and machine of its own: other tests add transitions to the shared machine. START, Available,
        // OutOfStock, Discontinued; the last-ranked state gets the most items, so ordering by count would show.
        String itemTypeName = "RegisterProjectionTestFacetOrderThrowaway";
        String machineName = "FacetOrderMachine";
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(
                itemTypeName, "created only for stateMachineFacet ordering test", List.of(), null, false, null)));
        UUID throwawayTypeId = schemaService.getAdminSchema().items().stream()
                .filter(item -> item.name().equals(itemTypeName))
                .findFirst().orElseThrow().id();
        List<UUID> createdItemIds = new ArrayList<>();
        try {
            new DomainInitializer() {}.initStateMachine(schemaService, throwawayTypeId, machineName,
                    List.of(
                            new DomainInitializer.StateDefinition("Available"),
                            new DomainInitializer.StateDefinition("OutOfStock"),
                            new DomainInitializer.StateDefinition("Discontinued")),
                    List.of(
                            new DomainInitializer.TransitionDefinition(DomainInitializer.START_STATE, "Available", "start"),
                            new DomainInitializer.TransitionDefinition("Available", "OutOfStock", "MarkOutOfStock"),
                            new DomainInitializer.TransitionDefinition("OutOfStock", "Available", "Restock"),
                            new DomainInitializer.TransitionDefinition("OutOfStock", "Discontinued", "Discontinue")));

            UUID discontinued1 = createItem(itemTypeName);
            UUID discontinued2 = createItem(itemTypeName);
            UUID discontinued3 = createItem(itemTypeName);
            UUID outOfStock = createItem(itemTypeName);
            UUID available = createItem(itemTypeName);
            UUID noState = createItem(itemTypeName); // never given a state -- the null bucket
            createdItemIds.addAll(List.of(discontinued1, discontinued2, discontinued3, outOfStock, available, noState));
            setStateForType(throwawayTypeId, discontinued1, machineName, "Discontinued");
            setStateForType(throwawayTypeId, discontinued2, machineName, "Discontinued");
            setStateForType(throwawayTypeId, discontinued3, machineName, "Discontinued");
            setStateForType(throwawayTypeId, outOfStock, machineName, "OutOfStock");
            setStateForType(throwawayTypeId, available, machineName, "Available");

            var spec = new CollectionProjectionSpec(itemTypeName, null, null, null, null,
                    null, null, List.of(machineName), null, null);
            ProjectionResult result = projectionEngine.project(throwawayTypeId, spec);

            assertThat(result.stateMachineFacets().get(machineName))
                    .extracting(FacetBucket::label, FacetBucket::count)
                    .containsExactly(
                            tuple("Available", 1L),
                            tuple("OutOfStock", 1L),
                            tuple("Discontinued", 3L),
                            tuple(null, 1L));
        } finally {
            if (!createdItemIds.isEmpty()) {
                webTestClient.post().uri("/api/mutation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(new MutationRequest(createdItemIds.stream().<ItemMutation>map(ItemDeleteMutation::new).toList(), List.of()))
                        .exchange()
                        .expectStatus().isOk();
            }
            schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(throwawayTypeId)));
        }
    }

    private UUID createItem(String itemTypeName) {
        MutationResponse response = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemCreateMutation(null, itemTypeName, Map.of())), List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();
        return response.items().get(0).itemId();
    }

    private void setStateForType(UUID itemTypeId, UUID itemId, String machineName, String stateName) {
        UUID smId = schemaService.resolveStateMachineId(itemTypeId, machineName);
        UUID stateId = schemaService.resolveStateId(smId, stateName);
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(smId, stateId), Set.of(), Set.of(), Set.of())), txn, actor, OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    @Test
    void invalidFacetFieldName_throwsIllegalArgumentException() {
        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                List.of("not a valid field; drop table books"), null, null, null, null);

        assertThatThrownBy(() -> project(spec)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unsupportedFacetFilterTypes_throwUnsupportedOperationException() {
        var rangeSpec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                null, List.of(new RangeFacetFilter("pageCount", null, null)), null, null, null);
        assertThatThrownBy(() -> project(rangeSpec)).isInstanceOf(UnsupportedOperationException.class);

        var dateRangeSpec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                null, List.of(new DateRangeFacetFilter("pageCount", LocalDate.now(), LocalDate.now())), null, null, null);
        assertThatThrownBy(() -> project(dateRangeSpec)).isInstanceOf(UnsupportedOperationException.class);
    }

    // --- Sorting and pagination ---

    @Test
    void sorting_byPropertyColumn_ordersAscendingOrDescendingAsRequested() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");
        createBook("Neuromancer", 300, true, "Fiction");

        assertThat(project(new CollectionProjectionSpec(BOOK_TYPE, "title", "ASC")).titles())
                .containsExactly("Dune", "Foundation", "Neuromancer");
        assertThat(project(new CollectionProjectionSpec(BOOK_TYPE, "title", "DESC")).titles())
                .containsExactly("Neuromancer", "Foundation", "Dune");
    }

    @Test
    void sorting_byIntPropertyColumn_ordersNumericallyNotLexicographically() {
        // pageCount is INTEGER: the JSONB ->> extraction is text, so without a numeric cast "10" sorts before "2".
        // Values chosen so lexicographic and numeric order genuinely differ.
        createBook("ten", 10, true, "Fiction");
        createBook("two", 2, true, "Fiction");
        createBook("one", 1, true, "Fiction");
        createBook("hundred", 100, true, "Fiction");

        assertThat(project(new CollectionProjectionSpec(BOOK_TYPE, "pageCount", "ASC")).titles())
                .containsExactly("one", "two", "ten", "hundred");
        assertThat(project(new CollectionProjectionSpec(BOOK_TYPE, "pageCount", "DESC")).titles())
                .containsExactly("hundred", "ten", "two", "one");
    }

    @Test
    void sorting_bySystemColumn_isAcceptedAlongsidePropertyColumns() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");

        // "itemId" is one of SYSTEM_SORT_COLUMNS -- resolved straight to a real column (ri.item_id) rather than going
        // through resolvePropertyId, unlike a property-name sort field.
        var spec = new CollectionProjectionSpec(BOOK_TYPE, "itemId", "ASC");
        assertThat(project(spec).titles()).hasSize(2);
    }

    @Test
    void pagination_limitAndOffset_selectTheCorrectSlice() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");
        createBook("Neuromancer", 300, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, "title", "ASC", null, null, null, null, 1, 1);
        assertThat(project(spec).titles()).containsExactly("Foundation");
    }

    @Test
    void pagination_offsetPastTheLastRow_returnsAnEmptyPageNotAnError() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");
        createBook("Neuromancer", 300, true, "Fiction");

        // offset == totalCount, and well past it: both must come back empty (the batch assembly fetches bind `IN
        // (:ids)`, which Postgres rejects for an empty list) with totalCount intact.
        var atEnd = new CollectionProjectionSpec(BOOK_TYPE, null, "title", "ASC", null, null, null, null, 3, 5);
        assertThat(project(atEnd).titles()).isEmpty();
        assertThat(project(atEnd).result().totalCount()).isEqualTo(3);

        var pastEnd = new CollectionProjectionSpec(BOOK_TYPE, null, "title", "ASC", null, null, null, null, 100, 5);
        assertThat(project(pastEnd).titles()).isEmpty();
        assertThat(project(pastEnd).result().totalCount()).isEqualTo(3);
    }

    @Test
    void pagination_nullLimit_stillReturnsEveryMatchingItemUnderTheDefaultCap() {
        createBook("Dune", 400, true, "Fiction");
        createBook("Foundation", 300, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, "title", "ASC");
        assertThat(project(spec).titles()).containsExactly("Dune", "Foundation");
    }

    // --- Link expansion ---

    @Test
    void projectedItem_includesLinkedItemsUnderTheirPerspectiveName() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");

        MutationResponse authorResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(
                        List.of(new ItemCreateMutation(null, "RegisterProjectionTestAuthor", Map.of("name", "Frank Herbert"))),
                        List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();
        UUID authorId = authorResponse.items().get(0).itemId();

        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                        new ExistingItemReference(bookId), "authors", new ExistingItemReference(authorId),
                        Map.of()))))
                .exchange()
                .expectStatus().isOk();

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId).orElseThrow();
        assertThat(book.links().get("authors"))
                .extracting(link -> link.item().properties().get("name"))
                .containsExactly("Frank Herbert");
    }

    // --- Multi-hop requested links ---

    private UUID createAuthorLinkedToBook(UUID bookId, String name) {
        MutationResponse authorResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(
                        List.of(new ItemCreateMutation(null, "RegisterProjectionTestAuthor", Map.of("name", name))),
                        List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();
        UUID authorId = authorResponse.items().get(0).itemId();

        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                        new ExistingItemReference(bookId), "authors", new ExistingItemReference(authorId),
                        Map.of()))))
                .exchange()
                .expectStatus().isOk();
        return authorId;
    }

    private void createPublisherLinkedToAuthor(UUID authorId, String name) {
        MutationResponse publisherResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(
                        List.of(new ItemCreateMutation(null, "RegisterProjectionTestPublisher", Map.of("name", name))),
                        List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();
        UUID publisherId = publisherResponse.items().get(0).itemId();

        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                        new ExistingItemReference(authorId), "publisher", new ExistingItemReference(publisherId),
                        Map.of()))))
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void requestedLinks_emptyMap_excludesAllLinks() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");
        createAuthorLinkedToBook(bookId, "Frank Herbert");

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId, Map.of())
                .orElseThrow();

        assertThat(book.links()).isEmpty();
    }

    @Test
    void requestedLinks_namedPerspectiveWithoutNestedSpec_expandsOneHopOnlyLikeTheDefault() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");
        UUID authorId = createAuthorLinkedToBook(bookId, "Frank Herbert");
        createPublisherLinkedToAuthor(authorId, "Ace Books");

        var requestedLinks = Map.of("authors", new LinkProjectionSpec(null));
        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId, requestedLinks)
                .orElseThrow();

        var author = book.links().get("authors").get(0).item();
        assertThat(author.properties().get("name")).isEqualTo("Frank Herbert");
        // No nested spec named for "authors" -- the Publisher one hop further isn't fetched, even though it exists,
        // matching today's plain single-hop default exactly.
        assertThat(author.links()).isEmpty();
    }

    @Test
    void requestedLinks_nestedSpec_recursesIntoTheNamedLinkOfTheLinkedItem() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");
        UUID authorId = createAuthorLinkedToBook(bookId, "Frank Herbert");
        createPublisherLinkedToAuthor(authorId, "Ace Books");

        var requestedLinks = Map.of("authors",
                new LinkProjectionSpec(Map.of("publisher", new LinkProjectionSpec(null))));
        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId, requestedLinks)
                .orElseThrow();

        var author = book.links().get("authors").get(0).item();
        assertThat(author.properties().get("name")).isEqualTo("Frank Herbert");
        assertThat(author.links().get("publisher"))
                .extracting(link -> link.item().properties().get("name"))
                .containsExactly("Ace Books");
    }

    // --- requested properties ---

    @Test
    void requestedProperties_null_returnsEveryProperty() {
        createBook("Dune", 400, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null, null, null, null, null, null, null,
                null, null, null);

        var item = project(spec).result().items().get(0);
        assertThat(item.properties()).containsEntry("title", "Dune").containsEntry("pageCount", 400)
                // genre's controlled list sets label == value (see fixture's own comment on why that's
                // still a real label, not "no label") -- rule 4 wraps it as {value,label} regardless.
                .containsEntry("genre", Map.of("value", "Fiction", "label", "Fiction"));
    }

    @Test
    void controlledListBackedProperty_withDistinctLabels_projectsAsValueLabelObject() {
        createBookWithCondition("Dune", "NEW");

        var item = project(new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                null, null, null, null, null)).result().items().get(0);

        assertThat(item.properties()).containsEntry("condition", Map.of("value", "NEW", "label", "Brand New"));
    }

    @Test
    void controlledListBackedProperty_withNoLabelsAtAll_projectsAsBareScalar() {
        createBookWithFormat("Dune", "Hardback");

        var item = project(new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,
                null, null, null, null, null)).result().items().get(0);

        assertThat(item.properties()).containsEntry("format", "Hardback");
    }

    @Test
    void requestedProperties_namedSubset_returnsOnlyThoseProperties() {
        createBook("Dune", 400, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null, null, null, null, null, null, null,
                List.of("title"), null, null);

        var item = project(spec).result().items().get(0);
        assertThat(item.properties()).containsOnlyKeys("title");
        assertThat(item.properties().get("title")).isEqualTo("Dune");
    }

    @Test
    void requestedProperties_emptyList_returnsNoProperties() {
        createBook("Dune", 400, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null, null, null, null, null, null, null,
                List.of(), null, null);

        var item = project(spec).result().items().get(0);
        assertThat(item.properties()).isEmpty();
    }

    @Test
    void requestedProperties_dotPath_restrictsToTheNamedNestedProperty() {
        createBook("Dune", 400, true, "Fiction", 20, null);

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null, null, null, null, null, null, null,
                List.of("dimensions.widthCm"), null, null);

        var item = project(spec).result().items().get(0);
        assertThat(item.properties()).containsOnlyKeys("dimensions");
        @SuppressWarnings("unchecked")
        var dimensions = (Map<String, Object>) item.properties().get("dimensions");
        assertThat(dimensions).containsEntry("widthCm", 20);
    }

    @Test
    void requestedProperties_bareGroupName_returnsEveryLeafUnderTheGroup() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("testCategory", category);
        properties.put("title", "Dune");
        properties.put("dimensions", Map.of("widthCm", 20, "material", "Hardcover"));
        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemCreateMutation(null, BOOK_TYPE, properties)), List.of()))
                .exchange()
                .expectStatus().isOk();

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null, null, null, null, null, null, null,
                List.of("dimensions"), null, null);

        var item = project(spec).result().items().get(0);
        // A bare group name (no leaf suffix) is unambiguous -- a group is never itself a leaf, so it can only mean
        // "everything under here," unlike requestedProperties_dotPath_... above, which names one specific leaf and gets
        // only that one back.
        assertThat(item.properties()).containsOnlyKeys("dimensions");
        @SuppressWarnings("unchecked")
        var dimensions = (Map<String, Object>) item.properties().get("dimensions");
        // dimensions.material's controlled list sets label == value (see fixture's own comment) -- still a real label,
        // so rule 4 wraps it as {value,label} regardless.
        assertThat(dimensions).containsEntry("widthCm", 20)
                .containsEntry("material", Map.of("value", "Hardcover", "label", "Hardcover"));
    }

    @Test
    void displayLabel_followsTheItemTypesPattern() {
        createBook("Dune", 400, true, "Fiction");

        var item = project(new CollectionProjectionSpec(BOOK_TYPE, null, null)).result().items().get(0);

        assertThat(item.displayLabel()).isEqualTo("Dune");
    }

    // The label identifies the item, so it's computed from the item's own properties, not from
    // whichever subset the caller asked to see.
    @Test
    void displayLabel_usesThePatternsPropertyEvenWhenItIsNotRequested() {
        createBook("Dune", 400, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null, null, null, null, null, null, null,
                List.of("pageCount"), null, null);

        var item = project(spec).result().items().get(0);
        assertThat(item.properties()).containsOnlyKeys("pageCount");
        assertThat(item.displayLabel()).isEqualTo("Dune");
    }

    @Test
    void displayLabel_isStillComputedWhenNoPropertiesAreRequested() {
        createBook("Dune", 400, true, "Fiction");

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null, null, null, null, null, null, null,
                List.of(), null, null);

        var item = project(spec).result().items().get(0);
        assertThat(item.properties()).isEmpty();
        assertThat(item.displayLabel()).isEqualTo("Dune");
    }

    @Test
    void displayLabel_singleItemProjection_usesThePatternsPropertyEvenWhenItIsNotRequested() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId,
                new RenderOptions(null, UserGrantsView.forAdmin(), false, false, List.of("pageCount"))).orElseThrow();

        assertThat(book.properties()).containsOnlyKeys("pageCount");
        assertThat(book.displayLabel()).isEqualTo("Dune");
    }

    @Test
    void requestedProperties_appliesOnlyToTheTopLevelItem_linkedItemStillReturnsAllOfItsOwnProperties() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");
        createAuthorLinkedToBook(bookId, "Frank Herbert");

        var requestedLinks = Map.of("authors", new LinkProjectionSpec(null));
        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId,
                new RenderOptions(requestedLinks, UserGrantsView.forAdmin(), true, true, List.of("title"))).orElseThrow();

        assertThat(book.properties()).containsOnlyKeys("title");
        var author = book.links().get("authors").get(0).item();
        // The top-level restriction to "title" must not leak into the linked author's own properties --
        // LinkProjectionSpec has no properties override of its own, so a linked item always returns everything, same as
        // before this feature existed.
        assertThat(author.properties()).containsEntry("name", "Frank Herbert");
    }

    // --- state-change projection ---

    @Test
    void stateChange_thenProjectOne_reflectsTheNewCurrentState() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");

        setState(bookId, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId).orElseThrow();
        assertThat(book.states().get(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE).currentState())
                .isEqualTo(RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);
    }

    @Test
    void projection_forAnItemNotInAMachine_surfacesTheMachineAsStartable() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId).orElseThrow();
        var s = book.states().get(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE);
        assertThat(s).isNotNull();
        assertThat(s.currentState()).isNull();
        assertThat(s.startable()).isTrue(); // admin
        assertThat(s.availableTransitions()).isEmpty();
    }

    /** A machine neither active nor startable by the caller is left out. */
    @Test
    void projection_forAnItemNotInAMachine_andNotStartable_omitsTheMachineEntirely() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");
        var noGrants = new UserGrantsView(false, java.util.Set.of(), java.util.Set.of(), java.util.Set.of(), java.util.Set.of(),
                java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of(),
                java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of(),
                UserGrantsView.BinaryLinkGrants.NONE);

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId, null, noGrants).orElseThrow();

        assertThat(book.states()).isNull();
    }

    /** Permissions and states are left out unless asked for, even for an admin. */
    @Test
    void projection_withoutIncludePermissionsOrIncludeStates_omitsBothByDefault() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");
        setState(bookId, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        // Scoped to this test's books: unscoped, the default page could miss them.
        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null);
        var book = project(spec).result().items().stream().filter(i -> i.itemId().equals(bookId)).findFirst().orElseThrow();

        assertThat(book.permissions()).isNull();
        assertThat(book.states()).isNull();
    }

    @Test
    void projection_forAnActiveMachine_listsTheCurrentStatesOutgoingTransitions() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");
        setState(bookId, RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE,
                RegisterProjectionTestDomainInitializer.OUT_OF_STOCK);

        var book = projectionEngine.projectOne(fixture.bookTypeId(), bookId).orElseThrow();
        var s = book.states().get(RegisterProjectionTestDomainInitializer.AVAILABILITY_MACHINE);
        assertThat(s.startable()).isFalse();
        assertThat(s.availableTransitions()).extracting(t -> t.name())
                .contains("Restock", "Discontinue"); // OutOfStock's outgoing transitions
    }

    // --- Schema-change table management ---

    /** A removed type keeps its table, and with it whatever its items held. */
    @Test
    void removingAnItemType_keepsItsRegisterTable() {
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(
                "RegisterProjectionTestThrowaway", "created only to be removed in this test", List.of(), null, false, null)));
        UUID throwawayTypeId = schemaService.getAdminSchema().items().stream()
                .filter(item -> item.name().equals("RegisterProjectionTestThrowaway"))
                .findFirst().orElseThrow().id();
        String tableName = RegisterStore.tableNameFor(throwawayTypeId);

        assertThat(tableExists(tableName)).isTrue();

        schemaService.applyMutations(List.of(new DeleteItemDefinitionMutation(throwawayTypeId)));

        assertThat(tableExists(tableName)).isTrue();
    }

    private boolean tableExists(String tableName) {
        return jdbcClient.sql("SELECT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = :tableName)")
                .param("tableName", tableName)
                .query(Boolean.class)
                .single();
    }

    // --- Malformed data defensive handling ---

    @Test
    void malformedPropertiesJsonInTheRegisterRow_failsClearlyRatherThanSilently() {
        UUID bookId = createBook("Dune", 400, true, "Fiction");
        String tableName = RegisterStore.tableNameFor(fixture.bookTypeId());

        // Valid JSON of the wrong shape: Postgres rejects anything malformed.
        jdbcClient.sql("UPDATE " + tableName + " SET properties = '[1, 2, 3]'::jsonb WHERE register_item_id = "
                        + "(SELECT id FROM register_item WHERE item_id = :itemId)")
                .param("itemId", bookId)
                .update();

        assertThatThrownBy(() -> projectionEngine.projectOne(fixture.bookTypeId(), bookId))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Failed to parse properties JSONB");
    }

    // No projection sees an UNCOMMITTED row: each test prepares a book through the coordinator without committing it.

    @Test
    void projectOne_ignoresAnUncommittedStagedRowByDefault() {
        UUID bookId = UUID.randomUUID();
        // Looked up by exact itemId below, same as createBook's own doc comment notes for
        // projectOne/setState -- no testCategory needed to scope this to the current test.
        coordinator.prepare(List.of(new ItemCreateEntry(bookId, fixture.bookTypeId(),
                Map.of(fixture.titlePropertyId(), "Ghost Edition"), Map.of(), Set.of())), UUID.randomUUID(), actor, OffsetDateTime.now());

        assertThat(projectionEngine.projectOne(fixture.bookTypeId(), bookId)).isEmpty();
    }

    @Test
    void project_ignoresAnUncommittedStagedRowByDefault() {
        UUID bookId = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(bookId, fixture.bookTypeId(),
                Map.of(fixture.titlePropertyId(), "Ghost Edition", fixture.testCategoryPropertyId(), category), Map.of(), Set.of())),
                UUID.randomUUID(), actor, OffsetDateTime.now());

        // AndPredicate with the testCategory scope, same as the project() test helper above --
        // belt-and-suspenders against cross-test pollution: a regression would have to leak past
        // both predicates together, which can only mean this specific staged row, not an unrelated
        // committed one.
        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, new AndPredicate(List.of(
                new PropertyValuePredicate("testCategory", Operator.EQUALS, category),
                new PropertyValuePredicate("title", Operator.EQUALS, "Ghost Edition"))));
        var result = projectionEngine.project(fixture.bookTypeId(), spec);

        assertThat(result.items()).isEmpty();
    }

    @Test
    void projectAcrossTypes_ignoresAnUncommittedStagedRowByDefault() {
        UUID bookId = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(bookId, fixture.bookTypeId(),
                Map.of(fixture.titlePropertyId(), "Ghost Edition", fixture.testCategoryPropertyId(), category), Map.of(), Set.of())),
                UUID.randomUUID(), actor, OffsetDateTime.now());

        var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, new AndPredicate(List.of(
                new PropertyValuePredicate("testCategory", Operator.EQUALS, category),
                new PropertyValuePredicate("title", Operator.EQUALS, "Ghost Edition"))));
        var result = projectionEngine.projectAcrossTypes(Set.of(fixture.bookTypeId()), spec);

        assertThat(result.items()).isEmpty();
    }
}
