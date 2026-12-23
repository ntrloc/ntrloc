/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Covers UserGroupAdminController: live's groups and their members, read-only. Reuses
// AuthorizationTestDataInitializer's standing fixture (root=admin, alice=non-admin) for
// admin-check tests -- see AccessAdminControllerIntegrationTest's own comment on why that's safe
// to read without risking cross-test contamination. Every created group/user below gets a
// UUID-suffixed name/email, so nothing here collides with that fixture or with other test
// methods sharing the same singleton Postgres container (see AbstractIntegrationTest's own
// comment).
class UserGroupAdminControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> getAsRoot(String uri) {
        return (List<Map<String, Object>>) (List<?>) webTestClient.get().uri(uri)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(Map.class)
                .returnResult()
                .getResponseBody();
    }

    // --- List ---

    @Test
    void listUserGroups_asAdmin_includesMemberCounts() {
        var group = userGroupStore.createUserGroup("group-" + UUID.randomUUID());
        var member = userStore.createUser("Member", "user-" + UUID.randomUUID() + "@example.com", false);
        userGroupStore.addUserToUserGroup(member.id(), group.id());

        List<Map<String, Object>> groups = getAsRoot("/api/admin/user-groups");

        assertThat(groups).filteredOn(g -> g.get("id").equals(group.id().toString()))
                .extracting(g -> g.get("memberCount")).containsExactly(1);
    }

    @Test
    void listUserGroups_asNonAdmin_isForbidden() {
        webTestClient.get().uri("/api/admin/user-groups")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("alice@example.com"))
                .exchange()
                .expectStatus().isForbidden();
    }

    // --- Members ---

    @Test
    void listMembers_asAdmin_returnsEveryMember() {
        var group = userGroupStore.createUserGroup("group-" + UUID.randomUUID());
        var member = userStore.createUser("Member", "user-" + UUID.randomUUID() + "@example.com", false);
        userGroupStore.addUserToUserGroup(member.id(), group.id());

        List<Map<String, Object>> members = getAsRoot("/api/admin/user-groups/" + group.id() + "/members");

        assertThat(members).extracting(m -> m.get("id")).containsExactly(member.id().toString());
    }

    @Test
    void listMembers_forAnUnknownUserGroup_returnsNotFound() {
        webTestClient.get().uri("/api/admin/user-groups/" + UUID.randomUUID() + "/members")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .exchange()
                .expectStatus().isNotFound();
    }

    // --- Changing ---

    // Groups and memberships change only through a changeset (docs/ntrloc-changesets-plan.md Phase 4): there's nothing here
    // to change one with.
    @Test
    void liveGroups_cantBeChangedHere() {
        var group = userGroupStore.createUserGroup("fixed-" + UUID.randomUUID());
        var user = userStore.createUser("Outsider", "outsider-" + UUID.randomUUID() + "@example.com", false);
        String root = "root@example.com";

        webTestClient.post().uri("/api/admin/user-groups").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(root))
                .bodyValue(Map.of("name", "new-" + UUID.randomUUID(), "parentUserGroupId", group.id())).exchange().expectStatus().isEqualTo(405);
        webTestClient.put().uri("/api/admin/user-groups/" + group.id()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(root))
                .bodyValue(Map.of("name", "renamed")).exchange().expectStatus().isNotFound();
        webTestClient.delete().uri("/api/admin/user-groups/" + group.id()).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(root))
                .exchange().expectStatus().isNotFound();
        webTestClient.post().uri("/api/admin/user-groups/" + group.id() + "/members").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(root))
                .bodyValue(Map.of("userId", user.id())).exchange().expectStatus().isEqualTo(405);

        assertThat(userGroupStore.findUserGroupById(group.id())).hasValueSatisfying(g -> assertThat(g.name()).isEqualTo(group.name()));
        assertThat(userGroupStore.listUserGroupMembers(group.id())).isEmpty();
    }
}
