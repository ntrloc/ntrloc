/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.Predicate;
import org.ntrloc.graph.inventory.lang.PredicateEvaluator;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.schema.view.UserSchemaService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.SortableFieldView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Queries over both held shapes: while some item may hold a property as a list, a filter matches a value held singly or
 * in a list (any element; not equals: none), and the property isn't sortable; once none may, both are as for any single
 * value.
 */
class HeldShapesQueryIntegrationTest extends AbstractIntegrationTest {

    private static final String ROOT = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private UserSchemaService userSchemaService;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private UserStore userStore;

    // genre was a set (revision 1) and is single now (revision 2): two films still hold sets, one a single value.
    @Test
    void whileSomeItemsHoldAList_filtersMatchEitherShape_andTheresNoSortingByIt() {
        String type = createType("genre", PropertyCardinality.SET);
        UUID genre = propertyId(type);
        UUID both = create(type, Map.of("genre", List.of("drama", "comedy")));
        UUID noir = create(type, Map.of("genre", List.of("noir")));
        updateCardinality(genre, PropertyCardinality.SINGLE);
        UUID single = create(type, Map.of("genre", "drama"));

        assertThat(ids(type, filter("genre", "EQUALS", "drama"))).containsExactlyInAnyOrder(both, single);
        assertThat(ids(type, filter("genre", "NOT_EQUALS", "drama"))).containsExactly(noir);
        assertThat(ids(type, filter("genre", "LIKE", "%med%"))).containsExactly(both);
        assertThat(sortRefusal(type, "genre")).isEqualTo("Items can't be sorted by 'genre' while some may hold more than one value");
        assertThat(sortableFields(type)).doesNotContain("genre");

        update(both, Map.of("genre", "comedy"));
        update(noir, Map.of("genre", "noir"));

        assertThat(ids(type, filter("genre", "EQUALS", "drama"))).containsExactly(single);
        assertThat(sortableFields(type)).contains("genre");
        assertThat(sortedIds(type, "genre")).containsExactly(both, single, noir);
    }

    // A property every revision has as a set is filtered by its elements too.
    @Test
    void aSetProperty_isFilteredByItsElements() {
        String type = createType("tags", PropertyCardinality.SET);
        UUID tagged = create(type, Map.of("tags", List.of("red", "blue")));
        create(type, Map.of("tags", List.of("green")));

        assertThat(ids(type, filter("tags", "EQUALS", "blue"))).containsExactly(tagged);
    }

    @Test
    void aGuard_readsAListByItsElements() {
        Predicate drama = new PropertyValuePredicate("genre", Operator.EQUALS, "drama");
        Predicate notDrama = new PropertyValuePredicate("genre", Operator.NOT_EQUALS, "drama");

        assertThat(PredicateEvaluator.evaluate(drama, Map.of("genre", List.of("comedy", "drama")), Map.of())).isTrue();
        assertThat(PredicateEvaluator.evaluate(notDrama, Map.of("genre", List.of("comedy", "drama")), Map.of())).isFalse();
        assertThat(PredicateEvaluator.evaluate(notDrama, Map.of("genre", List.of("noir")), Map.of())).isTrue();
    }

    // --- Helpers ---

    private static Map<String, Object> filter(String property, String operator, String value) {
        return Map.of("type", "PROPERTY_VALUE", "propertyName", property, "operator", operator, "value", value);
    }

    @SuppressWarnings("unchecked")
    private List<UUID> ids(String type, Map<String, Object> filter) {
        return items(Map.of("itemTypeName", type, "filter", filter, "limit", 50));
    }

    private List<UUID> sortedIds(String type, String field) {
        return items(Map.of("itemTypeName", type, "sort", List.of(Map.of("type", "PROPERTY", "property", field, "direction", "ASC")), "limit", 50));
    }

    @SuppressWarnings("unchecked")
    private List<UUID> items(Map<String, Object> body) {
        Map<String, Object> result = webTestClient.post().uri("/api/projection/collection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ROOT))
                .bodyValue(body).exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return ((List<Map<String, Object>>) result.get("items")).stream().map(i -> UUID.fromString((String) i.get("itemId"))).toList();
    }

    @SuppressWarnings("unchecked")
    private String sortRefusal(String type, String field) {
        Map<String, Object> body = new HashMap<>(Map.of("itemTypeName", type, "sort", List.of(Map.of("type", "PROPERTY", "property", field)), "limit", 50));
        Map<String, Object> error = webTestClient.post().uri("/api/projection/collection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ROOT))
                .bodyValue(body).exchange().expectStatus().isBadRequest().expectBody(Map.class).returnResult().getResponseBody();
        return (String) error.get("message");
    }

    private List<String> sortableFields(String type) {
        return userSchemaService.getProjectionSchema(root()).items().stream().filter(t -> t.name().equals(type)).findFirst().orElseThrow()
                .sortableFields().stream().map(SortableFieldView::name).toList();
    }

    private String createType(String property, PropertyCardinality cardinality) {
        String name = "Held" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d", List.of(
                new CreatePropertyDefinitionMutation(property, "d", PropertyType.STRING, cardinality, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        return name;
    }

    private UUID propertyId(String type) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(type)).findFirst().orElseThrow()
                .properties().getFirst().id();
    }

    private void updateCardinality(UUID property, PropertyCardinality cardinality) {
        var p = schemaService.getAdminSchema().items().stream().flatMap(i -> i.properties().stream()).filter(x -> x.id().equals(property))
                .findFirst().orElseThrow();
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(property, p.name(), "d", cardinality, PropertyUsage.OPTIONAL, false)));
    }

    private UUID create(String type, Map<String, Object> values) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, type, values)), List.of()), root())
                .items().getFirst().itemId();
    }

    private void update(UUID item, Map<String, Object> values) {
        processor.process(new MutationRequest(List.of(new ItemUpdateMutation(item, values)), List.of()), root());
    }

    private NtrlocPrincipal root() {
        var root = userStore.findUserByEmail(ROOT).orElseThrow();
        return TestPrincipals.of(root.id(), root.displayName(), root.email(), Set.of(), true);
    }
}
