package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStore;
import org.ntrloc.graph.db.partition.schema.repository.SchemaStore;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Covers AccessAdminController's group-permission CRUD, user-effective-permissions rollup,
// user-group listing, and item-type listing endpoints. Reuses AuthorizationTestDataInitializer's
// standing fixture (alice/bob/carol/root, group "viewers", AclTestPublicDoc's item-type:read
// grant -- see that class's own comment) for read-only assertions, since those never mutate it.
// Anything that WRITES a grant uses a freshly created, UUID-suffixed group instead, so this class
// can never leave state behind that could flip an assertion in AuthorizationEndpointsIntegrationTest
// (same shared singleton Postgres/schema -- see AbstractIntegrationTest's own comment on why).
//
// Grants are direct (item_type_id, principal_type, principal_id, permission) rows -- no category
// indirection -- so there's no "not assigned yet" branch to special-case the way the old
// category-routed implementation had; grant/revoke behave the same regardless of an item type's
// prior grant history.
class AccessAdminControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private GrantStore grantStore;

    @Autowired
    private SchemaStore schemaStore;

    private UUID publicDocId() {
        return schemaStore.getAllItems().stream()
                .filter(item -> item.name().equals("AclTestPublicDoc"))
                .findFirst()
                .orElseThrow()
                .id();
    }

    private UUID viewersUserGroupId() {
        return userGroupStore.findUserGroupByName("viewers").orElseThrow().id();
    }

    private UUID aliceId() {
        return userStore.findUserByEmail("alice@example.com").orElseThrow().id();
    }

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

    // --- Admin-only enforcement ---

    @Test
    void nonAdminCallerIsForbidden() {
        webTestClient.get().uri("/api/admin/users/" + aliceId() + "/user-groups")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("alice@example.com"))
                .exchange()
                .expectStatus().isForbidden();
    }

    // --- UserGroup permissions ---

    @Test
    void getUserGroupPermissions_showsTheStandingViewersGrant() {
        List<Map<String, Object>> permissions = getAsRoot("/api/admin/user-groups/" + viewersUserGroupId() + "/permissions");

        assertThat(permissions)
                .filteredOn(p -> p.get("itemTypeName").equals("AclTestPublicDoc"))
                .flatExtracting(p -> (List<String>) p.get("operations"))
                .contains("item-type:read");
    }

    @Test
    void getUserGroupPermissions_groupsMultipleOperationsOnTheSameItemTypeIntoOneEntry() {
        var group = userGroupStore.createUserGroup("access-admin-test-" + UUID.randomUUID());
        grantStore.grantItemTypeIfAbsent(publicDocId(), "USER_GROUP", group.id(), "item-type:read");
        grantStore.grantItemTypeIfAbsent(publicDocId(), "USER_GROUP", group.id(), "item-type:create");

        List<Map<String, Object>> permissions = getAsRoot("/api/admin/user-groups/" + group.id() + "/permissions");

        assertThat(permissions)
                .filteredOn(p -> p.get("itemTypeName").equals("AclTestPublicDoc"))
                .flatExtracting(p -> (List<String>) p.get("operations"))
                .containsExactlyInAnyOrder("item-type:read", "item-type:create");
    }

    @Test
    void getUserGroupPermissions_forUnknownUserGroup_returnsNotFound() {
        webTestClient.get().uri("/api/admin/user-groups/" + UUID.randomUUID() + "/permissions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void grantUserGroupPermission_addsAGrantThatWasNotPreviouslyThere() {
        var group = userGroupStore.createUserGroup("access-admin-test-" + UUID.randomUUID());
        assertThat(grantStore.findItemTypeGrant(publicDocId(), "USER_GROUP", group.id(), "item-type:read")).isEmpty();

        webTestClient.post().uri("/api/admin/user-groups/" + group.id() + "/permissions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeId", publicDocId().toString(), "operation", "item-type:read"))
                .exchange()
                .expectStatus().isNoContent();

        assertThat(grantStore.findItemTypeGrant(publicDocId(), "USER_GROUP", group.id(), "item-type:read")).isPresent();
    }

    @Test
    void grantUserGroupPermission_forUnknownUserGroup_returnsNotFound() {
        webTestClient.post().uri("/api/admin/user-groups/" + UUID.randomUUID() + "/permissions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeId", publicDocId().toString(), "operation", "item-type:read"))
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void grantUserGroupPermission_withoutAnItemTypeId_returnsBadRequest() {
        var group = userGroupStore.createUserGroup("access-admin-test-" + UUID.randomUUID());

        webTestClient.post().uri("/api/admin/user-groups/" + group.id() + "/permissions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("operation", "item-type:read"))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void grantUserGroupPermission_withAnUnrecognizedOperation_returnsBadRequest() {
        var group = userGroupStore.createUserGroup("access-admin-test-" + UUID.randomUUID());

        webTestClient.post().uri("/api/admin/user-groups/" + group.id() + "/permissions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeId", publicDocId().toString(), "operation", "item:read"))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void revokeUserGroupPermission_removesAnExistingGrant() {
        var group = userGroupStore.createUserGroup("access-admin-test-" + UUID.randomUUID());
        grantStore.grantItemTypeIfAbsent(publicDocId(), "USER_GROUP", group.id(), "item-type:read");

        webTestClient.method(org.springframework.http.HttpMethod.DELETE)
                .uri("/api/admin/user-groups/" + group.id() + "/permissions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeId", publicDocId().toString(), "operation", "item-type:read"))
                .exchange()
                .expectStatus().isNoContent();

        assertThat(grantStore.findItemTypeGrant(publicDocId(), "USER_GROUP", group.id(), "item-type:read")).isEmpty();
    }

    @Test
    void revokeUserGroupPermission_forUnknownUserGroup_returnsNotFound() {
        webTestClient.method(org.springframework.http.HttpMethod.DELETE)
                .uri("/api/admin/user-groups/" + UUID.randomUUID() + "/permissions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeId", publicDocId().toString(), "operation", "item-type:read"))
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void revokeUserGroupPermission_withoutAnItemTypeId_returnsBadRequest() {
        var group = userGroupStore.createUserGroup("access-admin-test-" + UUID.randomUUID());

        webTestClient.method(org.springframework.http.HttpMethod.DELETE)
                .uri("/api/admin/user-groups/" + group.id() + "/permissions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("operation", "item-type:read"))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void revokeUserGroupPermission_forAGrantThatDoesNotExist_returnsNotFound() {
        var group = userGroupStore.createUserGroup("access-admin-test-" + UUID.randomUUID());

        webTestClient.method(org.springframework.http.HttpMethod.DELETE)
                .uri("/api/admin/user-groups/" + group.id() + "/permissions")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeId", publicDocId().toString(), "operation", "item-type:read"))
                .exchange()
                .expectStatus().isNotFound();
    }

    // --- User effective permissions ---

    @Test
    void getUserEffectivePermissions_showsAGrantInheritedFromAUserGroup() {
        List<Map<String, Object>> permissions = getAsRoot("/api/admin/users/" + aliceId() + "/permissions");

        assertThat(permissions).anySatisfy(p -> {
            assertThat(p.get("itemTypeName")).isEqualTo("AclTestPublicDoc");
            List<Map<String, Object>> operations = (List<Map<String, Object>>) (List<?>) p.get("operations");
            assertThat(operations).anySatisfy(op -> {
                assertThat(op.get("operation")).isEqualTo("item-type:read");
                assertThat((List<String>) op.get("via")).contains("viewers");
            });
        });
    }

    @Test
    void getUserEffectivePermissions_groupsMultipleOperationsOnTheSameItemTypeIntoOneEntry() {
        var group = userGroupStore.createUserGroup("access-admin-test-" + UUID.randomUUID());
        var user = userStore.createUser("Multi-Op User", "access-admin-test-" + UUID.randomUUID() + "@example.com", false);
        userGroupStore.addUserToUserGroup(user.id(), group.id());
        grantStore.grantItemTypeIfAbsent(publicDocId(), "USER_GROUP", group.id(), "item-type:read");
        grantStore.grantItemTypeIfAbsent(publicDocId(), "USER_GROUP", group.id(), "item-type:create");

        List<Map<String, Object>> permissions = getAsRoot("/api/admin/users/" + user.id() + "/permissions");

        assertThat(permissions).anySatisfy(p -> {
            assertThat(p.get("itemTypeName")).isEqualTo("AclTestPublicDoc");
            List<Map<String, Object>> operations = (List<Map<String, Object>>) (List<?>) p.get("operations");
            assertThat(operations).extracting(op -> op.get("operation"))
                    .containsExactlyInAnyOrder("item-type:read", "item-type:create");
        });
    }

    @Test
    void getUserEffectivePermissions_forAUserInNoUserGroups_returnsAnEmptyList() {
        var user = userStore.createUser("No UserGroups", "access-admin-test-" + UUID.randomUUID() + "@example.com", false);

        List<Map<String, Object>> permissions = getAsRoot("/api/admin/users/" + user.id() + "/permissions");

        assertThat(permissions).isEmpty();
    }

    // --- User group memberships ---

    @Test
    void getUserGroups_listsEveryUserGroupTheUserBelongsTo() {
        List<Map<String, Object>> groups = getAsRoot("/api/admin/users/" + aliceId() + "/user-groups");

        assertThat(groups).extracting(g -> g.get("name")).contains("viewers");
    }

    // --- Schema item types ---

    @Test
    void listItemTypes_includesKnownItemTypes() {
        List<Map<String, Object>> itemTypes = getAsRoot("/api/admin/schema/item-types");

        assertThat(itemTypes).extracting(t -> t.get("name")).contains("AclTestPublicDoc");
    }
}
