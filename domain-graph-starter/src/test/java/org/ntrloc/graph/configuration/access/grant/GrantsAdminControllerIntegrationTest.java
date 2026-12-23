/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.ntrloc.graph.configuration.access.AccessService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// The grants API, read-only: a principal's own permissions, as compiled from the roles it holds
// (docs/ntrloc-roles-plan.md A.4). Each test works on a fresh group so nothing it grants can reach another.
class GrantsAdminControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private AccessService accessService;

    @Autowired
    private org.ntrloc.graph.TestRoles roles;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    private UUID newGroup() {
        return userGroupStore.createUserGroup("grants-api-" + UUID.randomUUID()).id();
    }

    private UUID newCategory() {
        return accessService.createCategory("grants-api-" + UUID.randomUUID(), "", "ITEM_TYPE", fixture.productTypeId()).id();
    }

    private static Map<String, Object> categoryPermission(UUID categoryId, String area, UUID targetId, String op) {
        var permission = new HashMap<String, Object>();
        permission.put("kind", "category");
        permission.put("categoryId", categoryId);
        permission.put("area", area);
        permission.put("targetId", targetId);
        permission.put("op", op);
        return permission;
    }

    private WebTestClient.ResponseSpec put(UUID groupId, Map<String, Object> permission, boolean value) {
        return webTestClient.put().uri("/api/admin/grants")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("principal", Map.of("kind", "group", "id", groupId), "permission", permission, "value", value))
                .exchange();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> permissionsOf(UUID groupId) {
        List<Map<String, Object>> body = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/admin/grants?principal=group:" + groupId)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        assertThat(body).hasSize(1);
        return (List<Map<String, Object>>) body.getFirst().get("permissions");
    }

    @Test
    void permissions_listWhatTheGroupsRolesCompileTo_andCantBeSetHere() {
        UUID group = newGroup();
        UUID category = newCategory();
        roles.viewer(fixture.productTypeId()).categories(category).properties(fixture.namePropertyId()).grantToGroup(group);

        assertThat(permissionsOf(group)).extracting(p -> p.get("kind") + " " + p.get("area") + " " + p.get("op"))
                .contains("itemType null read", "category item read", "category property read");
        put(group, categoryPermission(category, "item", null, "delete"), true).expectStatus().isEqualTo(405);
    }

    @Test
    void anUnknownPrincipal_isNotFound_andAMalformedOneABadRequest() {
        webTestClient.get().uri("/api/admin/grants?principal=group:" + UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isNotFound();
        webTestClient.get().uri("/api/admin/grants?principal=team:" + UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isBadRequest();
    }

    @Test
    void nonAdmins_areForbidden() {
        webTestClient.get().uri("/api/admin/grants/targets")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("alice@example.com"))
                .exchange().expectStatus().isForbidden();
    }

    @Test
    @SuppressWarnings("unchecked")
    void targets_listEachItemTypesGrantableParts_andTheCategories() {
        UUID category = newCategory();

        Map<String, Object> targets = webTestClient.get().uri("/api/admin/grants/targets")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();

        var product = ((List<Map<String, Object>>) targets.get("itemTypes")).stream()
                .filter(t -> t.get("id").equals(fixture.productTypeId().toString())).findFirst().orElseThrow();
        assertThat((List<Map<String, Object>>) product.get("properties"))
                .extracting(p -> p.get("id")).contains(fixture.namePropertyId().toString());
        assertThat((List<Map<String, Object>>) product.get("perspectives"))
                .extracting(p -> p.get("id")).contains(fixture.productPerspectiveId().toString());
        assertThat((List<Map<String, Object>>) targets.get("categories"))
                .extracting(m -> m.get("id")).contains(category.toString());
    }
}
