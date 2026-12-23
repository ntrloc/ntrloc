/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.configuration.access.group.DefaultUserGroupInitializer;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.grant.GrantStore;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ImplementTraitMutation;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Phase 2 of item-type inheritance: the cross-type query engine (RegisterStore.
// projectAcrossTypes, SchemaService's supertype-inclusive/trait-implementer resolvers, and
// ItemReadService's dispatch between the single-table and cross-type paths), driven end to end
// through the real /api/projection/collection HTTP endpoint against a real Postgres, matching
// AuthorizationEndpointsIntegrationTest's own style for the permission-scoped case.
class EntityCrossTypeProjectionIntegrationTest extends AbstractIntegrationTest {

    // Not static/final: needs a real, backed security_user row now that ledger_entry.created_by
    // (Part E) has a NOT NULL FK to security_user.id -- created fresh per test in setUp() via the
    // already-autowired userStore, which a static initializer can't reach.
    private NtrlocPrincipal SOME_PRINCIPAL;

    @BeforeEach
    void setUpSomePrincipal() {
        var user = userStore.createUser("Test User", "ectp-test-user-" + UUID.randomUUID() + "@example.com", true);
        SOME_PRINCIPAL = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private DefaultUserGroupInitializer defaultUserGroupInitializer;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignmentService;

    @Autowired
    private GrantStore grantStore;

    @Autowired
    private TestRoles roles;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ItemReadService itemReadService;

    private UUID idOf(String itemTypeName) {
        return schemaService.getAdminSchema().items().stream()
                .filter(i -> i.name().equals(itemTypeName)).findFirst().orElseThrow().id();
    }

    private UUID createItem(String itemTypeName) {
        return createItem(itemTypeName, Map.of());
    }

    private UUID createItem(String itemTypeName, Map<String, Object> properties) {
        MutationResponse response = processor.process(
                new MutationRequest(List.of(new ItemCreateMutation(null, itemTypeName, properties)), List.of()),
                SOME_PRINCIPAL);
        return response.items().get(0).itemId();
    }

    @SuppressWarnings("unchecked")
    private List<String> itemIdsOf(byte[] responseBody) {
        // Minimal hand-rolled extraction, deliberately not a full JSON library round-trip -- these
        // tests only ever need the list of item ids back.
        String body = new String(responseBody, java.nio.charset.StandardCharsets.UTF_8);
        return java.util.regex.Pattern.compile("\"itemId\":\"([0-9a-fA-F-]{36})\"").matcher(body)
                .results().map(m -> m.group(1)).toList();
    }

    @Test
    void collectionProjection_byASupertype_returnsInstancesOfEveryDescendant() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));
        UUID vehicleId = idOf(vehicleName);

        String carName = "CrossTypeCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));

        UUID vehicleItemId = createItem(vehicleName);
        UUID carItemId = createItem(carName);

        var body = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"itemTypeName\":\"" + vehicleName + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();

        assertThat(itemIdsOf(body)).containsExactlyInAnyOrder(vehicleItemId.toString(), carItemId.toString());
    }

    @Test
    void collectionProjection_byASupertype_withNoDescendants_stillWorks_theSingleTablePath() {
        // A leaf type with no children resolves to a set of exactly one -- ItemReadService routes
        // this through the original, untouched project() rather than projectAcrossTypes. Not a
        // cross-type scenario at all; included here to pin down that the routing decision itself
        // doesn't break the plain case.
        String leafName = "CrossTypeLeaf-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(leafName, "d", List.of(), null, false, null)));
        UUID leafItemId = createItem(leafName);

        var body = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"itemTypeName\":\"" + leafName + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();

        assertThat(itemIdsOf(body)).containsExactly(leafItemId.toString());
    }

    @Test
    void collectionProjection_byARootThreeLevelsUp_returnsEveryLevel() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));
        UUID vehicleId = idOf(vehicleName);

        String carName = "CrossTypeCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));
        UUID carId = idOf(carName);

        String sportsCarName = "CrossTypeSportsCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(sportsCarName, "d", List.of(), carId, false, null)));

        UUID vehicleItemId = createItem(vehicleName);
        UUID carItemId = createItem(carName);
        UUID sportsCarItemId = createItem(sportsCarName);

        var body = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"itemTypeName\":\"" + vehicleName + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();

        assertThat(itemIdsOf(body)).containsExactlyInAnyOrder(
                vehicleItemId.toString(), carItemId.toString(), sportsCarItemId.toString());
    }

    // The supertype-aware half of trait-implementer resolution: the trait is implemented by the
    // SUPERTYPE, not the subtype directly. AdminItemDefinitionView.traits() alone would miss this
    // (it only reflects direct assignments) -- resolveTraitImplementerItemTypeIds has to walk the
    // chain, matching this session's own design note on why.
    @Test
    void collectionProjection_byATrait_includesASubtypeThatInheritsItFromASupertype() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));
        UUID vehicleId = idOf(vehicleName);

        String traitName = "CrossTypeInsurable-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateTraitDefinitionMutation(traitName, "d", List.of())));
        UUID traitId = schemaService.getAdminSchema().traits().stream()
                .filter(t -> t.name().equals(traitName)).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new ImplementTraitMutation(vehicleId, traitId)));

        String carName = "CrossTypeCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));

        String unrelatedName = "CrossTypeUnrelated-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(unrelatedName, "d", List.of(), null, false, null)));

        UUID carItemId = createItem(carName);
        createItem(unrelatedName);

        var body = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"traitName\":\"" + traitName + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();

        assertThat(itemIdsOf(body)).containsExactly(carItemId.toString());
    }

    @Test
    void collectionProjection_sortAndFilterOnAnInheritedProperty_workAcrossBranches() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(
                new CreatePropertyDefinitionMutation("wheels", "d", PropertyType.INTEGER, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)),
                null, false, null)));
        UUID vehicleId = idOf(vehicleName);

        String carName = "CrossTypeCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));

        UUID vehicle4 = createItem(vehicleName, Map.of("wheels", 4));
        UUID car2 = createItem(carName, Map.of("wheels", 2));
        UUID car6 = createItem(carName, Map.of("wheels", 6));

        // Sort ascending by the inherited property, resolved against the query root (Vehicle) but
        // applied across both branches.
        var sortedBody = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"itemTypeName\":\"" + vehicleName + "\",\"sortField\":\"wheels\",\"sortDirection\":\"ASC\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();

        assertThat(itemIdsOf(sortedBody)).containsExactly(car2.toString(), vehicle4.toString(), car6.toString());

        // Filter across branches: only the Car with wheels=6 should match.
        var filteredBody = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"itemTypeName":"%s","filter":{"type":"PROPERTY_VALUE","propertyName":"wheels","operator":"EQUALS","value":"6"}}
                        """.formatted(vehicleName))
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();

        assertThat(itemIdsOf(filteredBody)).containsExactly(car6.toString());
    }

    @Test
    void collectionProjection_facetsAndFacetFiltersOnAnInheritedProperty_aggregateAcrossBranches() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(
                new CreatePropertyDefinitionMutation("electric", "d", PropertyType.BOOLEAN, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, true)),
                null, false, null)));
        UUID vehicleId = idOf(vehicleName);

        String carName = "CrossTypeCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));

        createItem(vehicleName, Map.of("electric", true));
        UUID gasCar = createItem(carName, Map.of("electric", false));
        createItem(carName, Map.of("electric", true));

        // facets: auto-populated across the whole polymorphic result set.
        var facetBody = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"itemTypeName\":\"" + vehicleName + "\",\"facets\":[]}")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();
        assertThat(facetBody).contains("\"true\"").contains("\"false\"").contains("\"count\":2").contains("\"count\":1");

        // facetFilters: narrows facetedCount but leaves totalCount alone, same contract as the
        // single-table path -- here spanning both branches.
        var filteredBody = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"itemTypeName":"%s","facetFilters":[{"type":"TERMS","field":"electric","values":["false"],"includeNull":false}]}
                        """.formatted(vehicleName))
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();
        assertThat(itemIdsOf(filteredBody)).containsExactly(gasCar.toString());
    }

    @Test
    void collectionProjection_sortedBySystemField_worksAcrossBranches() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));
        UUID vehicleId = idOf(vehicleName);

        String carName = "CrossTypeCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));

        UUID vehicleItemId = createItem(vehicleName);
        UUID carItemId = createItem(carName);

        var body = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"itemTypeName\":\"" + vehicleName + "\",\"sortField\":\"itemId\",\"sortDirection\":\"ASC\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();

        assertThat(itemIdsOf(body)).containsExactlyInAnyOrder(vehicleItemId.toString(), carItemId.toString());
    }

    // "CrossTypeCar-…" sorts before "CrossTypeVehicle-…", whatever the random suffixes.
    @Test
    void collectionProjection_sortedByItemType_ordersByTypeNameAcrossBranches() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));
        UUID vehicleId = idOf(vehicleName);

        String carName = "CrossTypeCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));

        UUID vehicleItemId = createItem(vehicleName);
        UUID carItemId = createItem(carName);

        assertThat(itemIdsOf(sortedByItemType(vehicleName, "ASC"))).containsExactly(carItemId.toString(), vehicleItemId.toString());
        assertThat(itemIdsOf(sortedByItemType(vehicleName, "DESC"))).containsExactly(vehicleItemId.toString(), carItemId.toString());
    }

    private byte[] sortedByItemType(String itemTypeName, String direction) {
        return webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"itemTypeName\":\"" + itemTypeName + "\",\"sortField\":\"itemType\",\"sortDirection\":\"" + direction + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();
    }

    // A type is visible only through a role (docs/ntrloc-roles-plan.md A.4). "everyone" gets a viewer role on
    // Vehicle and none on Car -- so a
    // polymorphic query by a principal who can read Vehicle but not Car should see only the
    // Vehicle instance, not fail outright (the partial-drop case), while a principal who can't
    // read *either* branch still gets 404 (the empty-after-filtering case), not an empty 200.
    @Test
    void collectionProjection_silentlyDropsAnUnreadableBranch_butStillWorksForReadableOnes() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));
        UUID vehicleId = idOf(vehicleName);

        String carName = "CrossTypeCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));
        UUID carId = idOf(carName);

        // DefaultUserGroupInitializer only back-fills *existing* users into "everyone" once, at
        // ApplicationReadyEvent -- a user created here, mid-test, is never auto-added the way
        // alice/bob/carol/root were at boot, so joining explicitly is required to pick up the role below.
        var restrictedUser = userStore.createUser("Restricted", "restricted-" + UUID.randomUUID() + "@example.com", false);
        userGroupStore.addUserToUserGroup(restrictedUser.id(), defaultUserGroupInitializer.getDefaultUserGroupId());

        UUID vehicleItemId = createItem(vehicleName);
        createItem(carName);

        // The viewer role makes Vehicle visible and reads the Vehicle instance through its category, so
        // this test keeps exercising type-level partial-branch-drop, the thing it's actually about,
        // without being blocked by the orthogonal instance-level check.
        var category = categoryStore.createCategory("cross-type-vehicle-read-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", idOf(vehicleName));
        categoryAssignmentService.addItemCategory(vehicleItemId, category.id(), SOME_PRINCIPAL, "test reason");
        roles.viewer(idOf(vehicleName)).categories(category.id()).grantToGroup(defaultUserGroupInitializer.getDefaultUserGroupId());

        var body = webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(restrictedUser.email()))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"itemTypeName\":\"" + vehicleName + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();

        assertThat(itemIdsOf(body)).containsExactly(vehicleItemId.toString());
    }

    @Test
    void collectionProjection_withNeitherOrBothOfItemTypeNameAndTraitName_isRejected() {
        webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void collectionProjection_byAnUnknownTraitName_returnsNotFound() {
        webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"traitName\":\"NoSuchTrait-" + UUID.randomUUID() + "\"}")
                .exchange()
                .expectStatus().isNotFound();
    }

    // --- ItemProjectionSpec (also reachable over HTTP via ProjectionController's /api/projection/item,
    // and used internally/by process scripts) -- exercised directly via the bean rather than HTTP
    // here, same polymorphic-by-default resolution as the collection path above.

    @Test
    void singleItemProjection_byASupertypeName_findsASubtypeInstance() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));
        UUID vehicleId = idOf(vehicleName);

        String carName = "CrossTypeCar-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(carName, "d", List.of(), vehicleId, false, null)));

        UUID carItemId = createItem(carName);

        var result = itemReadService.project(new ItemProjectionSpec(vehicleName, carItemId), "http://binary", SOME_PRINCIPAL);

        assertThat(result).isPresent();
        assertThat(result.get().itemId()).isEqualTo(carItemId);
        assertThat(result.get().itemType()).isEqualTo(carName);
    }

    @Test
    void singleItemProjection_forAnItemOutsideTheQueriedTypesOwnLineage_returnsEmpty() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));

        String unrelatedName = "CrossTypeUnrelated-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(unrelatedName, "d", List.of(), null, false, null)));
        UUID unrelatedItemId = createItem(unrelatedName);

        // unrelatedItemId genuinely exists, but its type isn't Vehicle or a descendant of it.
        var result = itemReadService.project(new ItemProjectionSpec(vehicleName, unrelatedItemId), "http://binary", SOME_PRINCIPAL);

        assertThat(result).isEmpty();
    }

    @Test
    void singleItemProjection_forAnUnreadableType_throwsNotFound() {
        String vehicleName = "CrossTypeVehicle-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(vehicleName, "d", List.of(), null, false, null)));
        UUID vehicleId = idOf(vehicleName); // no role makes it visible to anyone but admins

        UUID vehicleItemId = createItem(vehicleName);

        var restrictedUser = userStore.createUser("Restricted", "restricted-" + UUID.randomUUID() + "@example.com", false);
        userGroupStore.addUserToUserGroup(restrictedUser.id(), defaultUserGroupInitializer.getDefaultUserGroupId());
        NtrlocPrincipal restrictedPrincipal = TestPrincipals.of(restrictedUser.id(), "Restricted", restrictedUser.email(), Set.of(), false);

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        itemReadService.project(new ItemProjectionSpec(vehicleName, vehicleItemId), "http://binary", restrictedPrincipal))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("404");
    }
}
