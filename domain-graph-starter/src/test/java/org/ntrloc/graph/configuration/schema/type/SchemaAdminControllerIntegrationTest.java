/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.springframework.http.HttpHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Covers SchemaAdminController's schema/controlled-list/mutation endpoints. Uses a fresh,
// UUID-suffixed item type + property per test (via SchemaService directly) rather than
// CoordinatorTestDomainInitializer's shared fixture, since the controlled-list tests mutate a
// specific property's controlled-list state and shouldn't risk perturbing another test class's
// assumptions about that fixture.
class SchemaAdminControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    // Every endpoint requires an authenticated caller. root is AuthorizationTestDataInitializer's
    // seeded admin; a request that sets its own Authorization header still uses that one.
    @BeforeEach
    void authenticateAsRoot() {
        // The whole admin schema holds every fixture of the shared test run, which can outgrow the
        // client's default 256KB response buffer.
        webTestClient = webTestClient.mutate()
                .defaultHeader(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(4 * 1024 * 1024))
                .build();
    }

    @Autowired
    private SchemaService schemaService;

    private UUID createProperty() {
        String itemName = "SchemaAdminTest-" + UUID.randomUUID();
        String propName = "prop-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(itemName, "d", List.of(), null, false, null)));
        UUID itemId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(itemName)).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new AddPropertyDefinitionMutation(
                PropertyContainerKind.ITEM, itemId, propName, "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)));
        return schemaService.getAdminSchema().items().stream()
                .filter(i -> i.id().equals(itemId)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals(propName)).findFirst().orElseThrow().id();
    }

    @Test
    void getAdminSchema_returnsTheCurrentSchema() {
        String itemName = "SchemaAdminTest-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(itemName, "d", List.of(), null, false, null)));

        webTestClient.get().uri("/api/admin/schema")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items[?(@.name == '" + itemName + "')]").exists();
    }

    @Test
    void applyMutations_whenTheItemTypeChangedSinceTheEditorLoadedIt_returnsConflict() {
        String itemName = "SchemaAdminTest-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(itemName, "d", List.of(), null, false, null)));
        UUID itemId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(itemName)).findFirst().orElseThrow().id();

        webTestClient.post().uri("/api/admin/schema/mutations")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(List.of(java.util.Map.of("type", "EXPECT_ITEM", "id", itemId, "name", itemName,
                        "description", "not what it says now", "abstractType", false)))
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.message").value(message -> assertThat((String) message).contains("changed by someone else"));
    }

    @Test
    void getControlledList_forAPropertyWithNoList_returnsNotFound() {
        UUID propertyId = createProperty();

        webTestClient.get().uri("/api/admin/schema/properties/{id}/controlled-list", propertyId)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void createOrReplaceControlledList_forAPropertyWithNoExistingList_createsOne() {
        UUID propertyId = createProperty();

        webTestClient.put().uri("/api/admin/schema/properties/{id}/controlled-list", propertyId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(java.util.Map.of("name", "list-" + UUID.randomUUID(), "values", List.of(
                        java.util.Map.of("value", "A", "label", "Alpha"),
                        java.util.Map.of("value", "B", "label", "Beta"))))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.values.length()").isEqualTo(2)
                .jsonPath("$.values[0].value").isEqualTo("A");

        webTestClient.get().uri("/api/admin/schema/properties/{id}/controlled-list", propertyId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.values.length()").isEqualTo(2);
    }

    // Regression test: createOrReplaceControlledList used to write controlled lists directly,
    // bypassing schemaService.applyMutations (and therefore its cache-rebuild-and-broadcast tail)
    // entirely. Without an explicit refresh, GET /api/admin/schema kept serving its pre-write
    // cached snapshot -- controlledListId still null -- indefinitely, confirmed live against a
    // running dev server before SchemaService.refreshCache existed. This asserts the fix by
    // reading back through the same cached path (schemaService.getAdminSchema()), not just the
    // dedicated GET .../controlled-list endpoint (which always re-queries the DB fresh and so
    // would never have caught this).
    @Test
    void createOrReplaceControlledList_refreshesTheCachedAdminSchema() {
        UUID propertyId = createProperty();

        var putResponse = webTestClient.put().uri("/api/admin/schema/properties/{id}/controlled-list", propertyId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(java.util.Map.of("name", "list-" + UUID.randomUUID(), "values", List.of(
                        java.util.Map.of("value", "A", "label", "Alpha"))))
                .exchange()
                .expectStatus().isOk()
                .expectBody(SchemaAdminController.ControlledListResponse.class)
                .returnResult().getResponseBody();

        UUID cachedControlledListId = schemaService.getAdminSchema().items().stream()
                .flatMap(i -> i.properties().stream())
                .filter(p -> p.id().equals(propertyId))
                .findFirst().orElseThrow()
                .controlledListId();

        assertThat(cachedControlledListId).isEqualTo(putResponse.listId());
    }

    @Test
    void createOrReplaceControlledList_forAPropertyWithAnExistingList_replacesTheValues() {
        UUID propertyId = createProperty();
        webTestClient.put().uri("/api/admin/schema/properties/{id}/controlled-list", propertyId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(java.util.Map.of("name", "list-" + UUID.randomUUID(), "values", List.of(
                        java.util.Map.of("value", "Old", "label", "Old"))))
                .exchange()
                .expectStatus().isOk();

        webTestClient.put().uri("/api/admin/schema/properties/{id}/controlled-list", propertyId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(java.util.Map.of("name", "ignored-on-replace", "values", List.of(
                        java.util.Map.of("value", "New", "label", "New"))))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.values.length()").isEqualTo(1)
                .jsonPath("$.values[0].value").isEqualTo("New");
    }

    // Item-type inheritance: a rejected supertype mutation must surface as a friendly 400 with
    // the message in the body (via ApiExceptionHandler), not a bare 500 -- exercises that wiring
    // end to end through the real HTTP endpoint, not just SchemaService directly.
    @Test
    void applyMutations_settingASupertypeThatWouldCreateACycle_returnsBadRequestWithMessage() {
        String itemName = "SchemaAdminTest-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(itemName, "d", List.of(), null, false, null)));
        UUID itemId = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(itemName)).findFirst().orElseThrow().id();

        String rawJson = """
                [{"type":"UPDATE_ITEM","id":"%s","name":"%s","description":"d","supertypeId":"%s","abstractType":false}]
                """.formatted(itemId, itemName, itemId);

        var body = webTestClient.post().uri("/api/admin/schema/mutations")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(rawJson)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(java.util.Map.class)
                .returnResult().getResponseBody();

        assertThat((String) body.get("message")).contains("cycle");
    }

    @Test
    void applyMutations_appliesARawJsonMutationList() {
        String itemName = "SchemaAdminTest-" + UUID.randomUUID();
        String rawJson = """
                [{"type":"CREATE_ITEM","name":"%s","description":"d","properties":[],"supertypeId":null,"abstractType":false}]
                """.formatted(itemName);

        webTestClient.post().uri("/api/admin/schema/mutations")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(rawJson)
                .exchange()
                .expectStatus().isNoContent();

        assertThat(schemaService.getAdminSchema().items()).extracting(i -> i.name()).contains(itemName);
    }

    // --- Controlled lists as a first-class schema element ---

    @Test
    void getAdminSchema_includesControlledLists_withValueCountAndUsedBy() {
        UUID propertyId = createProperty();
        String listName = "list-" + UUID.randomUUID();
        String createList = """
                [{"type":"CREATE_CONTROLLED_LIST","name":"%s","valueType":"STRING",
                  "values":[{"value":"A","label":"Alpha"},{"value":"B","label":"Beta"}]}]
                """.formatted(listName);
        webTestClient.post().uri("/api/admin/schema/mutations")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(createList)
                .exchange().expectStatus().isNoContent();

        UUID listId = schemaService.getAdminSchema().controlledLists().stream()
                .filter(l -> l.name().equals(listName)).findFirst().orElseThrow().id();
        String attach = """
                [{"type":"SET_PROPERTY_CONTROLLED_LIST","propertyId":"%s",
                  "list":{"type":"EXISTING","listId":"%s"}}]
                """.formatted(propertyId, listId);
        webTestClient.post().uri("/api/admin/schema/mutations")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(attach)
                .exchange().expectStatus().isNoContent();

        webTestClient.get().uri("/api/admin/schema")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.controlledLists[?(@.name == '" + listName + "')]").exists();

        var listView = schemaService.getAdminSchema().controlledLists().stream()
                .filter(l -> l.id().equals(listId)).findFirst().orElseThrow();
        assertThat(listView.valueCount()).isEqualTo(2);
        assertThat(listView.usedBy()).extracting(u -> u.propertyId()).contains(propertyId);
    }

    @Test
    void getControlledListById_returnsTheValues_orNotFoundForAnUnknownId() {
        String listName = "list-" + UUID.randomUUID();
        String createList = """
                [{"type":"CREATE_CONTROLLED_LIST","name":"%s","valueType":"STRING",
                  "values":[{"value":"X","label":"Ex"}]}]
                """.formatted(listName);
        webTestClient.post().uri("/api/admin/schema/mutations")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(createList)
                .exchange().expectStatus().isNoContent();
        UUID listId = schemaService.getAdminSchema().controlledLists().stream()
                .filter(l -> l.name().equals(listName)).findFirst().orElseThrow().id();

        webTestClient.get().uri("/api/admin/schema/controlled-lists/{id}", listId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.name").isEqualTo(listName)
                .jsonPath("$.values.length()").isEqualTo(1)
                .jsonPath("$.values[0].value").isEqualTo("X");

        webTestClient.get().uri("/api/admin/schema/controlled-lists/{id}", UUID.randomUUID())
                .exchange()
                .expectStatus().isNotFound();
    }

    // Mirror of createOrReplaceControlledList_refreshesTheCachedAdminSchema for the list-centric
    // path: a POST /mutations carrying the new controlled-list types must rebuild the cached
    // AdminSchemaView, not just write through ControlledListStore.
    @Test
    void applyMutations_withControlledListTypes_refreshesTheCachedAdminSchema() {
        String listName = "list-" + UUID.randomUUID();
        String rawJson = """
                [{"type":"CREATE_CONTROLLED_LIST","name":"%s","valueType":"STRING","values":[]}]
                """.formatted(listName);

        webTestClient.post().uri("/api/admin/schema/mutations")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(rawJson)
                .exchange().expectStatus().isNoContent();

        assertThat(schemaService.getAdminSchema().controlledLists()).extracting(l -> l.name()).contains(listName);
    }
}
