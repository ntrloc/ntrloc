/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader;
import org.ntrloc.graph.configuration.access.grant.Permission;
import org.ntrloc.graph.security.identity.user.UserService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Groups and memberships changed in a changeset (docs/ntrloc-drafts-plan.md step 2.4): seen in the changeset,
// not in live, until the changeset is applied. Each test works on fresh groups and users.
class ChangesetGroupsIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String PRODUCT = "CoordinatorTestProduct";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserService userService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private AccessService accessService;

    @Autowired
    private org.ntrloc.graph.TestRoles roles;

    @Autowired
    private GrantStoreReader liveGrants;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    private String changesetId;
    private UUID root;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void startAChangeset() {
        discardOpenChangesets();
        root = userGroupStore.findUserGroupByName("everyone").orElseThrow().id();
        changesetId = (String) webTestClient.post().uri("/api/changesets").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("name", "Changeset groups test")).exchange().expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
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

    // --- Helpers ---

    private String changeset() {
        return "/api/changesets/" + changesetId + "/admin";
    }

    private static String unique(String name) {
        return name + "-" + UUID.randomUUID();
    }

    private UUID liveGroup(String name, UUID parent) {
        return userService.createUserGroup(name, parent).id();
    }

    private WebTestClient.RequestHeadersSpec<?> asAdmin(WebTestClient.RequestHeadersSpec<?> request) {
        return request.header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
    }

    @SuppressWarnings("unchecked")
    private UUID createInChangeset(String name, UUID parent) {
        Map<String, Object> created = asAdmin(webTestClient.post().uri(changeset() + "/user-groups").bodyValue(Map.of("name", name, "parentUserGroupId", parent)))
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return UUID.fromString((String) created.get("id"));
    }

    // The group as the changeset has it (or, deleted there, as live has it), with its version: what a change sends back.
    @SuppressWarnings("unchecked")
    private Map<String, Object> read(UUID group) {
        for (String list : List.of("/user-groups", "/user-groups/deleted")) {
            List<Map<String, Object>> groups = (List<Map<String, Object>>) (List<?>) asAdmin(webTestClient.get().uri(changeset() + list))
                    .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();
            var found = groups.stream().filter(g -> g.get("id").equals(group.toString())).findFirst();
            if (found.isPresent()) return found.get();
        }
        return Map.of("version", "l0", "parentIds", List.of());
    }

    private String version(UUID group) {
        return (String) read(group).get("version");
    }

    // Saves the group's name and parent together, as read, with one of them changed.
    @SuppressWarnings("unchecked")
    private WebTestClient.ResponseSpec save(UUID group, String name, UUID parent) {
        Map<String, Object> read = read(group);
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("name", name != null ? name : read.get("name"));
        List<String> parents = (List<String>) read.get("parentIds");
        body.put("parentUserGroupId", parent != null ? parent : parents.isEmpty() ? null : parents.getFirst());
        body.put("version", read.get("version"));
        return asAdmin(webTestClient.put().uri(changeset() + "/user-groups/" + group).bodyValue(body)).exchange();
    }

    private WebTestClient.ResponseSpec rename(UUID group, String name) {
        return save(group, name, null);
    }

    private WebTestClient.ResponseSpec move(UUID group, UUID parent) {
        return save(group, null, parent);
    }

    private WebTestClient.ResponseSpec delete(UUID group, boolean force) {
        return asAdmin(webTestClient.method(org.springframework.http.HttpMethod.DELETE).uri(changeset() + "/user-groups/" + group + "?force=" + force)
                .bodyValue(Map.of("version", version(group)))).exchange();
    }

    private WebTestClient.ResponseSpec addMember(UUID group, UUID user) {
        return asAdmin(webTestClient.post().uri(changeset() + "/user-groups/" + group + "/members")
                .bodyValue(Map.of("userId", user, "version", version(group)))).exchange();
    }

    private WebTestClient.ResponseSpec removeMember(UUID group, UUID user) {
        return asAdmin(webTestClient.method(org.springframework.http.HttpMethod.DELETE).uri(changeset() + "/user-groups/" + group + "/members/" + user)
                .bodyValue(Map.of("version", version(group)))).exchange();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Map<String, Object>> changesetGroupsByName() {
        List<Map<String, Object>> groups = (List<Map<String, Object>>) (List<?>) asAdmin(webTestClient.get().uri(changeset() + "/user-groups"))
                .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();
        Map<String, Map<String, Object>> byName = new java.util.HashMap<>();
        groups.forEach(g -> byName.put((String) g.get("name"), g));
        return byName;
    }

    @SuppressWarnings("unchecked")
    private List<String> changesetMemberEmails(UUID group) {
        List<Map<String, Object>> members = (List<Map<String, Object>>) (List<?>) asAdmin(webTestClient.get().uri(changeset() + "/user-groups/" + group + "/members"))
                .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();
        return members.stream().map(m -> (String) m.get("email")).toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> changes() {
        return asAdmin(webTestClient.get().uri("/api/changesets/" + changesetId + "/changes")).exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> groupChanges() {
        return (List<Map<String, Object>>) changes().get("groups");
    }

    @SuppressWarnings("unchecked")
    private List<String> changesetLogKinds() {
        List<Map<String, Object>> entries = (List<Map<String, Object>>) (List<?>) asAdmin(webTestClient.get().uri("/api/changesets/" + changesetId + "/log"))
                .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();
        return entries.stream().map(e -> (String) e.get("kind")).toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> apply() {
        return asAdmin(webTestClient.post().uri("/api/changesets/" + changesetId + "/apply")).exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
    }

    private UserStore.UserRecord freshUser() {
        return userService.createUser("Changeset Groups User", unique("changeset-groups") + "@example.com", false);
    }

    private Permission productRead() {
        return new Permission(Permission.ITEM_TYPE, fixture.productTypeId(), null, null, null, "read");
    }

    // --- Creating ---

    @Test
    void aGroupCreatedInTheChangeset_isThereOnlyInTheChangeset_untilApplied_andKeepsItsId() {
        String name = unique("created");
        UUID id = createInChangeset(name, root);

        assertThat(changesetGroupsByName()).containsKey(name);
        assertThat(userGroupStore.findUserGroupById(id)).isEmpty();
        assertThat(groupChanges()).singleElement().satisfies(c -> assertThat(c).containsEntry("created", true).containsEntry("name", name));

        apply();

        assertThat(userGroupStore.findUserGroupById(id)).hasValueSatisfying(g -> {
            assertThat(g.name()).isEqualTo(name);
            assertThat(g.parentId()).isEqualTo(root);
        });
    }

    @Test
    void aMemberGivenToAChangesetGroup_goesWithItToLive() {
        UUID id = createInChangeset(unique("granted"), root);
        var user = freshUser();
        addMember(id, user.id()).expectStatus().isOk();

        apply();

        assertThat(userGroupStore.listUserGroupMembers(id)).extracting(UserStore.UserRecord::id).containsExactly(user.id());
    }

    @Test
    void aSubgroupOfAChangesetGroup_isCreatedAfterIt() {
        UUID parent = createInChangeset(unique("parent"), root);
        UUID child = createInChangeset(unique("child"), parent);

        apply();

        assertThat(userGroupStore.findUserGroupById(child).orElseThrow().parentId()).isEqualTo(parent);
    }

    @Test
    void aNameTakenInTheChangeset_isRefused_whetherLiveOrChangeseted() {
        String liveName = unique("taken");
        liveGroup(liveName, root);
        String changesetName = unique("changeseted");
        createInChangeset(changesetName, root);

        asAdmin(webTestClient.post().uri(changeset() + "/user-groups").bodyValue(Map.of("name", liveName, "parentUserGroupId", root)))
                .exchange().expectStatus().isEqualTo(409);
        asAdmin(webTestClient.post().uri(changeset() + "/user-groups").bodyValue(Map.of("name", changesetName, "parentUserGroupId", root)))
                .exchange().expectStatus().isEqualTo(409);
    }

    // --- Renaming and moving ---

    @Test
    void aGroupNeedsAName_inTheChangesetAsInLive() {
        UUID g = liveGroup(unique("named"), root);
        rename(g, " ").expectStatus().isBadRequest();
        asAdmin(webTestClient.post().uri(changeset() + "/user-groups").bodyValue(Map.of("name", " ", "parentUserGroupId", root)))
                .exchange().expectStatus().isBadRequest();
    }

    @Test
    void aRenameInTheChangeset_leavesLiveAlone_andSettingItBack_isNoChange() {
        String name = unique("named");
        UUID id = liveGroup(name, root);
        String renamed = unique("renamed");

        rename(id, renamed).expectStatus().isOk();
        assertThat(changesetGroupsByName()).containsKey(renamed).doesNotContainKey(name);
        assertThat(userGroupStore.findUserGroupById(id).orElseThrow().name()).isEqualTo(name);
        assertThat(groupChanges()).singleElement().satisfies(c -> assertThat(c).containsEntry("name", renamed).containsEntry("baseName", name));

        rename(id, name).expectStatus().isOk();
        assertThat(groupChanges()).isEmpty();
    }

    @Test
    void aMoveInTheChangeset_isAppliedToLive() {
        UUID from = liveGroup(unique("from"), root);
        UUID to = liveGroup(unique("to"), root);
        UUID moving = liveGroup(unique("moving"), from);

        move(moving, to).expectStatus().isOk();
        assertThat(userGroupStore.findUserGroupById(moving).orElseThrow().parentId()).isEqualTo(from);
        assertThat(groupChanges()).singleElement().satisfies(c -> assertThat(c)
                .containsEntry("parentId", to.toString()).containsEntry("baseParentId", from.toString()));

        apply();

        assertThat(userGroupStore.findUserGroupById(moving).orElseThrow().parentId()).isEqualTo(to);
    }

    @Test
    void aMoveThatWouldMakeACycleInTheChangeset_isRefused() {
        UUID a = liveGroup(unique("a"), root);
        UUID b = createInChangeset(unique("b"), a);

        move(a, b).expectStatus().isBadRequest();
    }

    @Test
    void movesAreAppliedParentFirst_soLiveNeverHasACycle() {
        // Live: outer > inner. Changeset: inner up to the root, then outer under inner -- the other way round.
        UUID outer = liveGroup(unique("outer"), root);
        UUID inner = liveGroup(unique("inner"), outer);
        move(inner, root).expectStatus().isOk();
        move(outer, inner).expectStatus().isOk();

        apply();

        assertThat(userGroupStore.findUserGroupById(inner).orElseThrow().parentId()).isEqualTo(root);
        assertThat(userGroupStore.findUserGroupById(outer).orElseThrow().parentId()).isEqualTo(inner);
    }

    @Test
    void liveCatchingUpWithAChange_takesItOffTheList() {
        UUID id = liveGroup(unique("caught-up"), root);
        String renamed = unique("caught-up-renamed");
        rename(id, renamed).expectStatus().isOk();

        userService.renameUserGroup(id, renamed);

        assertThat(groupChanges()).isEmpty();
    }

    // --- Deleting and restoring ---

    @Test
    void aGroupDeletedInTheChangeset_isGoneOnlyThere_andApplyDeletesItWithItsGrants() {
        UUID id = liveGroup(unique("doomed"), root);
        roles.typeVisibleTo(fixture.productTypeId(), "USER_GROUP", id);

        delete(id, false).expectStatus().isOk();
        assertThat(changesetGroupsByName().values()).noneMatch(g -> g.get("id").equals(id.toString()));
        assertThat(userGroupStore.findUserGroupById(id)).isPresent();

        apply();

        assertThat(userGroupStore.findUserGroupById(id)).isEmpty();
        assertThat(liveGrants.getPermissions("USER_GROUP", id)).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void theGroupsAChangesetDeletes_areListedAsLiveHasThem() {
        UUID parent = liveGroup(unique("deleted-parent"), root);
        UUID child = liveGroup(unique("deleted-child"), parent);
        userService.addMember(freshUser().id(), child);
        delete(parent, true).expectStatus().isOk();

        List<Map<String, Object>> deleted = (List<Map<String, Object>>) (List<?>) asAdmin(webTestClient.get().uri(changeset() + "/user-groups/deleted"))
                .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();

        assertThat(deleted).extracting(g -> g.get("id")).containsExactlyInAnyOrder(parent.toString(), child.toString());
        assertThat(deleted).filteredOn(g -> g.get("id").equals(child.toString())).singleElement()
                .satisfies(g -> assertThat(g).containsEntry("memberCount", 1).containsEntry("parentIds", List.of(parent.toString())));
    }

    @Test
    void aGroupWithSubgroups_isDeletedInTheChangesetOnlyWithForce() {
        UUID parent = liveGroup(unique("parent"), root);
        UUID child = liveGroup(unique("child"), parent);

        delete(parent, false).expectStatus().isEqualTo(409);
        delete(parent, true).expectStatus().isOk();

        apply();

        assertThat(userGroupStore.findUserGroupById(parent)).isEmpty();
        assertThat(userGroupStore.findUserGroupById(child)).isEmpty();
    }

    @Test
    void everyone_cantBeDeletedInTheChangeset() {
        delete(root, true).expectStatus().isForbidden();
    }

    @Test
    void restoringADeletedGroup_bringsBackWhatTheChangesetHadChangedAboutIt() {
        UUID id = liveGroup(unique("restored"), root);
        String renamed = unique("restored-renamed");
        rename(id, renamed).expectStatus().isOk();
        delete(id, false).expectStatus().isOk();

        asAdmin(webTestClient.post().uri(changeset() + "/user-groups/" + id + "/restore").bodyValue(Map.of("version", version(id)))).exchange().expectStatus().isOk();

        assertThat(changesetGroupsByName()).containsKey(renamed);
    }

    @Test
    void aChangesetGroupDeletedAgain_leavesNothingBehind() {
        UUID id = createInChangeset(unique("fleeting"), root);
        addMember(id, freshUser().id()).expectStatus().isOk();

        delete(id, false).expectStatus().isOk();

        assertThat(groupChanges()).isEmpty();
        assertThat(((List<?>) changes().get("memberships"))).isEmpty();
        apply();
        assertThat(userGroupStore.findUserGroupById(id)).isEmpty();
    }

    // --- Floating on live ---

    @Test
    void aLiveChange_showsInTheChangeset_alongsideTheChangesetsOwn() {
        UUID group = liveGroup(unique("floating"), root);
        var changeseted = freshUser();
        addMember(group, changeseted.id()).expectStatus().isOk();
        assertThat(changesetMemberEmails(group)).containsExactly(changeseted.email());

        var joinedInLive = freshUser();
        userService.addMember(joinedInLive.id(), group);
        String renamedInLive = unique("floating-renamed");
        userService.renameUserGroup(group, renamedInLive);

        assertThat(changesetMemberEmails(group)).containsExactlyInAnyOrder(changeseted.email(), joinedInLive.email());
        assertThat(changesetGroupsByName()).containsKey(renamedInLive);
    }

    // --- Memberships ---

    @Test
    void membersAddedAndRemovedInTheChangeset_changeOnlyTheChangeset_untilApplied() {
        UUID group = liveGroup(unique("team"), root);
        var joining = freshUser();
        var leaving = freshUser();
        userService.addMember(leaving.id(), group);

        addMember(group, joining.id()).expectStatus().isOk();
        removeMember(group, leaving.id()).expectStatus().isOk();

        assertThat(changesetMemberEmails(group)).containsExactly(joining.email());
        assertThat(userGroupStore.listUserGroupMembers(group)).extracting(UserStore.UserRecord::id).containsExactly(leaving.id());
        assertThat(((List<?>) changes().get("memberships"))).hasSize(2);

        apply();

        assertThat(userGroupStore.listUserGroupMembers(group)).extracting(UserStore.UserRecord::id).containsExactly(joining.id());
    }

    @Test
    void aUsersGroupsInTheChangeset_includeTheChangesetsMemberships() {
        UUID group = liveGroup(unique("joined"), root);
        var user = freshUser();
        addMember(group, user.id()).expectStatus().isOk();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> groups = (List<Map<String, Object>>) (List<?>) asAdmin(webTestClient.get().uri(changeset() + "/users/" + user.id() + "/user-groups"))
                .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();
        assertThat(groups).extracting(g -> g.get("id")).contains(group.toString());
    }

    @Test
    void aParticipantJoiningAGroupInTheChangeset_getsItsGrantsInASandboxShowingIt_only() {
        UUID readers = liveGroup(unique("readers"), root);
        roles.typeVisibleTo(fixture.productTypeId(), "USER_GROUP", readers);
        var user = freshUser();
        addMember(readers, user.id()).expectStatus().isOk();
        String sandboxId = (String) asAdmin(webTestClient.post().uri("/api/sandbox").bodyValue(Map.of("name", "Groups sandbox", "changesetId", changesetId)))
                .exchange().expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody().get("id");
        asAdmin(webTestClient.post().uri("/api/sandbox/" + sandboxId + "/participants").bodyValue(Map.of("userId", user.id())))
                .exchange().expectStatus().isNoContent();

        assertThat(schemaItemTypes("/api/sandbox/" + sandboxId, user.email())).contains(PRODUCT);
        assertThat(schemaItemTypes("/api", user.email())).doesNotContain(PRODUCT);
        asAdmin(webTestClient.post().uri("/api/sandbox/" + sandboxId + "/close")).exchange().expectStatus().isOk();
    }

    @SuppressWarnings("unchecked")
    private List<String> schemaItemTypes(String base, String email) {
        Map<String, Object> schema = webTestClient.get().uri(base + "/schema/projection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return ((List<Map<String, Object>>) schema.get("items")).stream().map(i -> (String) i.get("name")).toList();
    }

    // --- The record ---

    @Test
    void eachChange_isInTheChangesetsChangelog() {
        UUID live = liveGroup(unique("logged"), root);
        UUID changeseted = createInChangeset(unique("logged-changeset"), root);
        rename(live, unique("logged-renamed")).expectStatus().isOk();
        move(live, changeseted).expectStatus().isOk();
        addMember(changeseted, freshUser().id()).expectStatus().isOk();
        delete(live, false).expectStatus().isOk();

        assertThat(changesetLogKinds()).containsSubsequence("group.created", "group.renamed", "group.moved", "membership.added", "group.deleted");
    }

    @Test
    void onlyAdmins_changeGroupsInAChangeset_aNonAdminFindsNoChangeset() {
        var user = freshUser();

        webTestClient.post().uri(changeset() + "/user-groups").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(user.email()))
                .bodyValue(Map.of("name", unique("sneaky"), "parentUserGroupId", root)).exchange().expectStatus().isNotFound();
    }
}
