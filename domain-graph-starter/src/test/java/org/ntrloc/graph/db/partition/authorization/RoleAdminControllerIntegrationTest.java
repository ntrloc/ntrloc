package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.partition.authorization.RoleAdminController.HeldRoleView;
import org.ntrloc.graph.db.partition.authorization.RoleAdminController.RoleView;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// The role admin API (docs/ntrloc-roles-plan.md C.1), through real HTTP and real tokens.
class RoleAdminControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private AccessService accessService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    private UUID category() {
        return accessService.createCategory("ra-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
    }

    private Map<String, Object> editorBody(String name, UUID category) {
        return Map.of("itemTypeId", fixture.productTypeId(), "name", name, "kind", "EDITOR", "canDelete", true,
                "categoryIds", List.of(category),
                "properties", List.of(Map.of("propertyId", fixture.namePropertyId())),
                "links", List.of(Map.of("perspectiveId", fixture.productPerspectiveId(), "canAdd", true, "canEdit", true,
                        "canRemove", false, "properties", List.of(Map.of("propertyId", fixture.rolePropertyId())),
                        "addProperties", List.of(Map.of("propertyId", fixture.rolePropertyId())))));
    }

    private WebTestClient.ResponseSpec post(Object body, String as) {
        return webTestClient.post().uri("/api/admin/roles").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(as))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }

    private RoleView create(Object body) {
        return post(body, ADMIN).expectStatus().isCreated().expectBody(RoleView.class).returnResult().getResponseBody();
    }

    @Test
    void aRole_isCreatedAndReadBack() {
        RoleView created = create(editorBody("Editors " + UUID.randomUUID(), category()));

        RoleView read = webTestClient.get().uri("/api/admin/roles/" + created.id()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk().expectBody(RoleView.class).returnResult().getResponseBody();

        assertThat(read).isEqualTo(created);
        assertThat(read.links().getFirst().canAdd()).isTrue();
        assertThat(read.links().getFirst().canEdit()).isTrue();
        assertThat(read.links().getFirst().addProperties()).hasSize(1);
        assertThat(read.properties()).hasSize(1);
    }

    @Test
    void aCreatorsPrefill_travelsAsJson() {
        RoleView created = create(Map.of("itemTypeId", fixture.productTypeId(), "name", "Creators " + UUID.randomUUID(), "kind", "CREATOR",
                "properties", List.of(Map.of("propertyId", fixture.colorPropertyId(), "prefill", "RED"))));

        assertThat(created.properties().getFirst().prefill().asString()).isEqualTo("RED");
    }

    @Test
    void anInvalidRole_isRefusedWithEveryProblem() {
        Map<String, Object> body = Map.of("itemTypeId", fixture.productTypeId(), "name", " ", "kind", "VIEWER");

        RoleAdminController.ProblemsView problems = post(body, ADMIN).expectStatus().isBadRequest()
                .expectBody(RoleAdminController.ProblemsView.class).returnResult().getResponseBody();
        assertThat(problems.problems()).extracting(RoleValidator.Problem::path).contains("name", "categories");
    }

    @Test
    void aNameUsedTwiceForTheType_isAConflict() {
        String name = "Same " + UUID.randomUUID();
        create(editorBody(name, category()));

        post(editorBody(name, category()), ADMIN).expectStatus().isEqualTo(409);
    }

    @Test
    void replacingAndDeleting_work_andUnknownRolesAreNotFound() {
        RoleView created = create(editorBody("Editors " + UUID.randomUUID(), category()));
        UUID other = category();
        Map<String, Object> narrower = Map.of("itemTypeId", fixture.productTypeId(), "name", created.name(), "kind", "EDITOR",
                "categoryIds", List.of(other));

        RoleView replaced = webTestClient.put().uri("/api/admin/roles/" + created.id()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(narrower).exchange()
                .expectStatus().isOk().expectBody(RoleView.class).returnResult().getResponseBody();
        assertThat(replaced.categoryIds()).containsExactly(other);
        assertThat(replaced.links()).isEmpty();

        webTestClient.delete().uri("/api/admin/roles/" + created.id()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isNoContent();
        webTestClient.get().uri("/api/admin/roles/" + created.id()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isNotFound();
    }

    @Test
    void assignments_andTheRolesAUserHolds_directlyAndThroughGroups() {
        RoleView direct = create(editorBody("Direct " + UUID.randomUUID(), category()));
        RoleView viaGroup = create(editorBody("Via group " + UUID.randomUUID(), category()));
        UUID user = userStore.createUser("Holder", "ra-" + UUID.randomUUID() + "@example.com", false).id();
        UUID group = userGroupStore.createUserGroup("ra-" + UUID.randomUUID()).id();
        userGroupStore.addUserToUserGroup(user, group);

        assign(direct.id(), "USER", user);
        assign(viaGroup.id(), "USER_GROUP", group);

        List<HeldRoleView> held = webTestClient.get().uri("/api/admin/roles/held?principalType=USER&principalId=" + user)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange()
                .expectStatus().isOk().expectBodyList(HeldRoleView.class).returnResult().getResponseBody();
        assertThat(held).extracting(HeldRoleView::roleId).contains(direct.id(), viaGroup.id()); // and whatever "everyone" holds
        assertThat(held).filteredOn(h -> h.roleId().equals(viaGroup.id())).extracting(h -> h.via().principalId()).containsExactly(group);

        webTestClient.delete().uri("/api/admin/roles/" + direct.id() + "/assignments/USER/" + user)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isNoContent();
        webTestClient.delete().uri("/api/admin/roles/" + direct.id() + "/assignments/USER/" + user)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isNotFound();
    }

    @Test
    void assigningToSomeoneWhoDoesntExist_isNotFound() {
        RoleView role = create(editorBody("Editors " + UUID.randomUUID(), category()));

        webTestClient.put().uri("/api/admin/roles/" + role.id() + "/assignments/USER/" + UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isNotFound();
    }

    @Test
    void nonAdmins_cantManageRoles() {
        String email = "ra-" + UUID.randomUUID() + "@example.com";
        userStore.createUser("Not admin", email, false);

        post(editorBody("Editors " + UUID.randomUUID(), category()), email).expectStatus().isForbidden();
    }

    private void assign(UUID roleId, String principalType, UUID principalId) {
        webTestClient.put().uri("/api/admin/roles/" + roleId + "/assignments/" + principalType + "/" + principalId)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isNoContent();
    }
}
