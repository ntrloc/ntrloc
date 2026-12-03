package org.ntrloc.graph.changeset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.partition.authorization.RoleService;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.RoleStoreReader;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Roles and assignments in a changeset (docs/ntrloc-changesets-plan.md Phase 1), through its API: changed there,
// untouched in live until the changeset is applied, and reconciled when live changes the same role first. Each test
// has one open changeset and a category on the fixture's product type for its roles.
class ChangesetRolesIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private TestRoles roles;

    @Autowired
    private RoleService roleService;

    @Autowired
    private RoleStoreReader liveRoles;

    @Autowired
    private UserStore userStore;

    private String changesetId;
    private UUID category;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void anOpenChangeset() {
        discardOpenChangesets();
        changesetId = (String) post("/api/changesets", Map.of("name", "Roles test")).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        category = roles.category(fixture.productTypeId());
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenChangesets() {
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) get("/api/changesets").expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var changeset : open) post("/api/changesets/" + changeset.get("id") + "/discard", Map.of()).expectStatus().isOk();
    }

    // --- Changed in the changeset, not live ---

    @Test
    void aRoleMadeInTheChangeset_isAmongItsRoles_andNotLives() {
        UUID roleId = createInChangeset("Readers " + UUID.randomUUID());

        assertThat(changesetRoleIds()).contains(roleId.toString());
        assertThat(liveRoles.findRole(roleId)).isEmpty();
        assertThat(changes().get("roles")).asList().singleElement().satisfies(c ->
                assertThat((Map<String, Object>) c).containsEntry("roleId", roleId.toString()).containsEntry("change", "CREATED"));
    }

    @Test
    void editingALiveRole_inTheChangeset_leavesLiveAsItWas() {
        Role live = roles.viewer(fixture.productTypeId()).categories(category).create();

        save(live.id(), read(live.id()), Map.of("name", live.name() + " (renamed)")).expectStatus().isOk();

        assertThat(read(live.id())).containsEntry("name", live.name() + " (renamed)");
        assertThat(liveRoles.findRole(live.id()).orElseThrow().name()).isEqualTo(live.name());
    }

    // Who holds a role is saved with the rest of it.
    @Test
    void assigningInTheChangeset_leavesLiveAssignmentsAlone() {
        Role live = roles.viewer(fixture.productTypeId()).categories(category).create();
        UUID user = newUser();

        save(live.id(), read(live.id()), Map.of("assignments", List.of(Map.of("principalType", "USER", "principalId", user)))).expectStatus().isOk();

        assertThat(read(live.id()).get("assignments")).asList().hasSize(1);
        assertThat(liveRoles.getAssignments(live.id())).isEmpty();
    }

    // --- Versions: one role, one element (notes §51) ---

    @Test
    void twoSavesOfTheSameRole_fromTheSameVersion_clash_andTheSecondIsRefused() {
        Role live = roles.viewer(fixture.productTypeId()).categories(category).create();
        Map<String, Object> alicesRead = read(live.id());
        Map<String, Object> bobsRead = read(live.id());

        save(live.id(), alicesRead, Map.of("assignments", List.of(Map.of("principalType", "USER", "principalId", newUser())))).expectStatus().isOk();
        save(live.id(), bobsRead, Map.of("name", live.name() + " (Bob)")).expectStatus().isEqualTo(409);

        assertThat(read(live.id())).containsEntry("name", live.name());
        assertThat(read(live.id()).get("assignments")).asList().hasSize(1);
    }

    @Test
    void savesOfDifferentRoles_dontClash() {
        Role a = roles.viewer(fixture.productTypeId()).categories(category).create();
        Role b = roles.viewer(fixture.productTypeId()).categories(category).create();
        Map<String, Object> readA = read(a.id());
        Map<String, Object> readB = read(b.id());

        save(a.id(), readA, Map.of("name", a.name() + " (A)")).expectStatus().isOk();
        save(b.id(), readB, Map.of("name", b.name() + " (B)")).expectStatus().isOk();
    }

    @Test
    void eachSave_movesTheRolesVersionOn_andASaveWithoutOne_isRefused() {
        Role live = roles.viewer(fixture.productTypeId()).categories(category).create();
        Map<String, Object> before = read(live.id());

        Map<String, Object> saved = save(live.id(), before, Map.of("name", live.name() + " (1)")).expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();

        assertThat(saved.get("version")).isNotEqualTo(before.get("version")).isEqualTo(read(live.id()).get("version"));
        Map<String, Object> unversioned = new HashMap<>(read(live.id()));
        unversioned.remove("version");
        put(roles() + "/" + live.id(), unversioned).expectStatus().isBadRequest();
    }

    // --- Applied ---

    @Test
    void applying_makesTheRole_withItsId_andItsAssignments_inLive() {
        UUID user = newUser();
        Map<String, Object> body = new HashMap<>(body("Applied " + UUID.randomUUID()));
        body.put("assignments", List.of(Map.of("principalType", "USER", "principalId", user)));
        UUID roleId = UUID.fromString((String) post(roles(), body).expectStatus().isCreated().expectBody(Map.class).returnResult()
                .getResponseBody().get("id"));

        post("/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isOk();

        assertThat(liveRoles.findRole(roleId)).isPresent();
        assertThat(liveRoles.getAssignments(roleId)).extracting(Role.Assignment::principalId).containsExactly(user);
    }

    @Test
    void aRoleDeletedInTheChangeset_goesFromLive_whenItsApplied() {
        Role live = roles.viewer(fixture.productTypeId()).categories(category).create();

        webTestClient.method(HttpMethod.DELETE).uri(roles() + "/" + live.id()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("version", read(live.id()).get("version"))).exchange().expectStatus().isNoContent();
        assertThat(liveRoles.findRole(live.id())).isPresent();

        post("/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isOk();
        assertThat(liveRoles.findRole(live.id())).isEmpty();
    }

    // --- Reconciled with live ---

    @Test
    @SuppressWarnings("unchecked")
    void liveChangingARoleTheChangesetChanged_isAConflict_settledByKeepingTheChangesets() {
        Role live = roles.viewer(fixture.productTypeId()).categories(category).create();
        save(live.id(), read(live.id()), Map.of("name", live.name() + " (changeset)")).expectStatus().isOk();

        roleService.updateRole(withName(live, live.name() + " (live)"));

        Map<String, Object> change = (Map<String, Object>) ((List<?>) changes().get("roles")).getFirst();
        assertThat((List<Map<String, Object>>) change.get("reconcile")).singleElement()
                .satisfies(r -> assertThat(r).containsEntry("kind", "CONFLICT").containsEntry("choices", List.of("KEEP", "USE_LIVE")));
        post("/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isEqualTo(409);

        post("/api/changesets/" + changesetId + "/reconcile-role", Map.of("roleId", live.id(), "resolution", "KEEP", "version", change.get("version")))
                .expectStatus().isOk();
        post("/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isOk();

        assertThat(liveRoles.findRole(live.id()).orElseThrow().name()).isEqualTo(live.name() + " (changeset)");
    }

    // --- Refused ---

    @Test
    void aRoleThatDoesntFit_orTakesAnotherRolesName_isRefused_withItsProblems() {
        String name = "Taken " + UUID.randomUUID();
        createInChangeset(name);

        post(roles(), Map.of("itemTypeId", fixture.productTypeId(), "name", name, "kind", "VIEWER", "categoryIds", List.of(category)))
                .expectStatus().isBadRequest().expectBody().jsonPath("$.problems[0].path").isEqualTo("name");
        post(roles(), Map.of("itemTypeId", fixture.productTypeId(), "name", "No categories", "kind", "VIEWER"))
                .expectStatus().isBadRequest().expectBody().jsonPath("$.problems[0].path").isEqualTo("categories");
    }

    @Test
    void aNonAdmin_findsNoChangesetRoles() {
        webTestClient.get().uri(roles()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor("alice@example.com")).exchange()
                .expectStatus().isNotFound();
    }

    // --- Helpers ---

    private String roles() {
        return "/api/changesets/" + changesetId + "/roles";
    }

    private Map<String, Object> body(String name) {
        return Map.of("itemTypeId", fixture.productTypeId(), "name", name, "kind", "VIEWER", "categoryIds", List.of(category));
    }

    private static Role withName(Role role, String name) {
        return new Role(role.id(), role.itemTypeId(), name, role.description(), role.kind(), role.canDelete(), role.categoryIds(),
                role.properties(), role.links(), role.transitionIds(), role.stateMachineStartIds());
    }

    // The role as the changeset has it, with its version: what a save sends back.
    @SuppressWarnings("unchecked")
    private Map<String, Object> read(UUID roleId) {
        return get(roles() + "/" + roleId).expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
    }

    // Saves the role as read, with these fields changed: whole, with the version it was read at.
    private WebTestClient.ResponseSpec save(UUID roleId, Map<String, Object> read, Map<String, Object> changes) {
        Map<String, Object> body = new HashMap<>(read);
        body.putAll(changes);
        return put(roles() + "/" + roleId, body);
    }

    @SuppressWarnings("unchecked")
    private UUID createInChangeset(String name) {
        return UUID.fromString((String) post(roles(), body(name)).expectStatus().isCreated().expectBody(Map.class).returnResult()
                .getResponseBody().get("id"));
    }

    @SuppressWarnings("unchecked")
    private List<String> changesetRoleIds() {
        return ((List<Map<String, Object>>) (List<?>) get(roles() + "?itemTypeId=" + fixture.productTypeId()).expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody()).stream().map(r -> (String) r.get("id")).toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> changes() {
        return get("/api/changesets/" + changesetId + "/changes").expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
    }

    private UUID newUser() {
        return userStore.createUser("Role holder", "cs-roles-" + UUID.randomUUID() + "@example.com", false).id();
    }

    private WebTestClient.ResponseSpec get(String uri) {
        return webTestClient.get().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange();
    }

    private WebTestClient.ResponseSpec post(String uri, Object body) {
        return webTestClient.post().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).bodyValue(body).exchange();
    }

    private WebTestClient.ResponseSpec put(String uri, Object body) {
        return webTestClient.put().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).bodyValue(body).exchange();
    }
}
