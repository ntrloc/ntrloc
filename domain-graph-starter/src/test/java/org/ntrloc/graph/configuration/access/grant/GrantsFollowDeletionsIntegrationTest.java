/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.ntrloc.graph.configuration.access.AccessService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Live stays consistent on its own (docs/ntrloc-system-model-notes.md §13.2): when a user or a group goes, so
// do its role assignments and the grants compiled for it -- in the tables and in the grant view permission
// checks read. (What a role names can't go while it does: RolesHoldOffSchemaChangesIntegrationTest.)
class GrantsFollowDeletionsIntegrationTest extends AbstractIntegrationTest {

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
    private TestRoles roles;

    @Autowired
    private GrantStoreReader grants;

    @Autowired
    private CoordinatorTestDomainInitializer products;

    @Autowired
    private JdbcClient jdbcClient;

    private Permission createProducts() {
        return Permission.itemType(products.productTypeId(), "create");
    }

    private UUID newCategory() {
        return accessService.createCategory("deletions-" + UUID.randomUUID(), "", "ITEM_TYPE", products.productTypeId()).id();
    }

    // Grant rows and role assignments for the principal.
    private long grantRows(UUID principalId) {
        return jdbcClient.sql("""
                SELECT (SELECT COUNT(*) FROM authorization_role_assignment WHERE principal_id = :id)
                     + (SELECT COUNT(*) FROM category_grant WHERE principal_id = :id)
                """).param("id", principalId).query(Long.class).single();
    }

    private void createsProducts(String principalType, UUID principalId) {
        roles.creator(products.productTypeId()).grantTo(principalType, principalId);
    }

    private void readsItems(String principalType, UUID principalId) {
        roles.viewer(products.productTypeId()).categories(newCategory()).grantTo(principalType, principalId);
    }

    // Groups are deleted in live by applying a changeset that deletes them (docs/ntrloc-changesets-plan.md Phase 4): the
    // changeset's delete answers with its status; a refused one leaves nothing to apply, and the changeset is discarded.
    @SuppressWarnings("unchecked")
    private int deleteGroup(UUID groupId, boolean force) {
        String changeset = "/api/changesets/" + webTestClient.post().uri("/api/changesets").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("name", "Deleting")).exchange().expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody().get("id");
        List<Map<String, Object>> groups = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri(changeset + "/admin/user-groups")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk().expectBodyList(Map.class)
                .returnResult().getResponseBody();
        String version = (String) groups.stream().filter(g -> g.get("id").equals(groupId.toString())).findFirst().orElseThrow().get("version");
        int status = webTestClient.method(org.springframework.http.HttpMethod.DELETE).uri(changeset + "/admin/user-groups/" + groupId + "?force=" + force)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).bodyValue(Map.of("version", version)).exchange()
                .returnResult(Void.class).getStatus().value();
        webTestClient.post().uri(changeset + (status == 200 ? "/apply" : "/discard")).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk();
        return status;
    }

    @Test
    void deletingAGroup_deletesItsGrants() {
        UUID group = userGroupStore.createUserGroup("deleted-" + UUID.randomUUID()).id();
        createsProducts("USER_GROUP", group);
        readsItems("USER_GROUP", group);

        assertThat(deleteGroup(group, false)).isEqualTo(200);

        assertThat(grantRows(group)).isZero();
        assertThat(grants.getPermissions("USER_GROUP", group)).isEmpty();
    }

    @Test
    void deletingAGroupWithSubgroups_isRefused_andKeepsEverything() {
        UUID parent = userGroupStore.createUserGroup("parent-" + UUID.randomUUID()).id();
        UUID child = userGroupStore.createUserGroup("child-" + UUID.randomUUID(), parent).id();
        createsProducts("USER_GROUP", child);

        assertThat(deleteGroup(parent, false)).isEqualTo(409);

        assertThat(userGroupStore.findUserGroupById(parent)).isPresent();
        assertThat(grants.getPermissions("USER_GROUP", child)).contains(createProducts());
    }

    @Test
    void forcingIt_deletesTheSubgroups_andAllTheirGrants() {
        UUID parent = userGroupStore.createUserGroup("parent-" + UUID.randomUUID()).id();
        UUID child = userGroupStore.createUserGroup("child-" + UUID.randomUUID(), parent).id();
        UUID grandchild = userGroupStore.createUserGroup("grandchild-" + UUID.randomUUID(), child).id();
        createsProducts("USER_GROUP", parent);
        readsItems("USER_GROUP", grandchild);

        assertThat(deleteGroup(parent, true)).isEqualTo(200);

        assertThat(userGroupStore.findUserGroupById(child)).isEmpty();
        assertThat(userGroupStore.findUserGroupById(grandchild)).isEmpty();
        assertThat(grantRows(parent) + grantRows(grandchild)).isZero();
        assertThat(grants.getPermissions("USER_GROUP", grandchild)).isEmpty();
    }

    @Test
    void deletingAUser_deletesTheirGrants() {
        UUID user = userStore.createUser("Deleted", "deleted-" + UUID.randomUUID() + "@example.com", false).id();
        createsProducts("USER", user);

        webTestClient.delete().uri("/api/admin/users/" + user).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isNoContent();

        assertThat(grantRows(user)).isZero();
        assertThat(grants.getPermissions("USER", user)).isEmpty();
    }
}
