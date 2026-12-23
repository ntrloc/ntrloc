/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.AccessService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.role.RoleAdminController.HeldRoleView;
import org.ntrloc.graph.configuration.access.role.RoleAdminController.RoleView;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// The role admin API (docs/ntrloc-roles-plan.md C.1), through real HTTP and real tokens: roles are made and changed
// in a changeset (/api/changesets/{id}/roles, the same shapes), applied, and read back through live's API, which
// no longer changes them itself (docs/ntrloc-changesets-plan.md step 1.3). Each test starts with an open changeset.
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

    private String changesetId;

    @BeforeEach
    void anOpenChangeset() {
        discardOpenChangesets();
        changesetId = startChangeset();
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenChangesets() {
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/changesets")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var changeset : open) {
            webTestClient.post().uri("/api/changesets/" + changeset.get("id") + "/discard").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                    .exchange().expectStatus().isOk();
        }
    }

    @Test
    void aRole_isCreatedInAChangeset_andReadBackFromLive_onceApplied() {
        RoleView created = create(editorBody("Editors " + UUID.randomUUID(), category()));
        apply();

        RoleView read = live(created.id()).expectStatus().isOk().expectBody(RoleView.class).returnResult().getResponseBody();

        // As made, but live's has no changeset version.
        assertThat(read).usingRecursiveComparison().ignoringFields("version").isEqualTo(created);
        assertThat(read.version()).isNull();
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
    void aNameUsedTwiceForTheType_isRefused() {
        String name = "Same " + UUID.randomUUID();
        create(editorBody(name, category()));

        post(editorBody(name, category()), ADMIN).expectStatus().isBadRequest().expectBody().jsonPath("$.problems[0].path").isEqualTo("name");
    }

    @Test
    void replacingAndDeleting_work_andUnknownRolesAreNotFound() {
        RoleView created = create(editorBody("Editors " + UUID.randomUUID(), category()));
        apply();
        UUID other = category();
        Map<String, Object> narrower = Map.of("itemTypeId", fixture.productTypeId(), "name", created.name(), "kind", "EDITOR",
                "categoryIds", List.of(other));

        changesetId = startChangeset();
        Map<String, Object> narrowerAsRead = new java.util.HashMap<>(narrower);
        narrowerAsRead.put("version", read(created.id()).get("version"));
        webTestClient.put().uri(roles() + "/" + created.id()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(narrowerAsRead).exchange().expectStatus().isOk();
        apply();
        RoleView replaced = live(created.id()).expectStatus().isOk().expectBody(RoleView.class).returnResult().getResponseBody();
        assertThat(replaced.categoryIds()).containsExactly(other);
        assertThat(replaced.links()).isEmpty();

        changesetId = startChangeset();
        webTestClient.method(org.springframework.http.HttpMethod.DELETE).uri(roles() + "/" + created.id())
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).bodyValue(Map.of("version", read(created.id()).get("version")))
                .exchange().expectStatus().isNoContent();
        apply();
        live(created.id()).expectStatus().isNotFound();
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
        apply();

        List<HeldRoleView> held = webTestClient.get().uri("/api/admin/roles/held?principalType=USER&principalId=" + user)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange()
                .expectStatus().isOk().expectBodyList(HeldRoleView.class).returnResult().getResponseBody();
        assertThat(held).extracting(HeldRoleView::roleId).contains(direct.id(), viaGroup.id()); // and whatever "everyone" holds
        assertThat(held).filteredOn(h -> h.roleId().equals(viaGroup.id())).extracting(h -> h.via().principalId()).containsExactly(group);

        changesetId = startChangeset();
        saveAssignments(direct.id(), List.of()).expectStatus().isOk();
        assertThat(read(direct.id()).get("assignments")).asList().isEmpty();
    }

    @Test
    void assigningToSomeoneWhoDoesntExist_isRefused() {
        RoleView role = create(editorBody("Editors " + UUID.randomUUID(), category()));

        saveAssignments(role.id(), List.of(Map.of("principalType", "USER", "principalId", UUID.randomUUID()))).expectStatus().isBadRequest();
    }

    @Test
    void nonAdmins_cantManageRoles() {
        String email = "ra-" + UUID.randomUUID() + "@example.com";
        userStore.createUser("Not admin", email, false);

        post(editorBody("Editors " + UUID.randomUUID(), category()), email).expectStatus().isNotFound();
    }

    // Roles change only through a changeset.
    @Test
    void live_noLongerChangesRoles() {
        webTestClient.post().uri("/api/admin/roles").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(editorBody("Live " + UUID.randomUUID(), category())).exchange()
                .expectStatus().isEqualTo(405);
    }

    // --- Helpers ---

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

    private String roles() {
        return "/api/changesets/" + changesetId + "/roles";
    }

    @SuppressWarnings("unchecked")
    private String startChangeset() {
        return (String) webTestClient.post().uri("/api/changesets").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("name", "Role API test")).exchange().expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
    }

    private void apply() {
        webTestClient.post().uri("/api/changesets/" + changesetId + "/apply").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk();
    }

    private WebTestClient.ResponseSpec post(Object body, String as) {
        return webTestClient.post().uri(roles()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(as))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }

    private RoleView create(Object body) {
        return post(body, ADMIN).expectStatus().isCreated().expectBody(RoleView.class).returnResult().getResponseBody();
    }

    private WebTestClient.ResponseSpec live(UUID roleId) {
        return webTestClient.get().uri("/api/admin/roles/" + roleId).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange();
    }

    // Who holds the role is saved with the rest of it: the role as read, with its assignments replaced.
    private void assign(UUID roleId, String principalType, UUID principalId) {
        @SuppressWarnings("unchecked")
        List<Object> held = new java.util.ArrayList<>((List<Object>) read(roleId).get("assignments"));
        held.add(Map.of("principalType", principalType, "principalId", principalId));
        saveAssignments(roleId, held).expectStatus().isOk();
    }

    private WebTestClient.ResponseSpec saveAssignments(UUID roleId, List<?> assignments) {
        Map<String, Object> body = new java.util.HashMap<>(read(roleId));
        body.put("assignments", assignments);
        return webTestClient.put().uri(roles() + "/" + roleId).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> read(UUID roleId) {
        return webTestClient.get().uri(roles() + "/" + roleId).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange()
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
    }
}
