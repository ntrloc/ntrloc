/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.UserService;
import org.ntrloc.graph.configuration.access.group.UserGroupStore.UserGroupRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Group and membership changes live has put in question (docs/ntrloc-system-model-notes.md §13.4.1, plan
// step 2.5): conflicts, settled by keeping the changeset's change or live's; changes no longer valid, settled
// by editing or abandoning them; and the cases that aren't either. Apply waits for all of them.
class ChangesetGroupConflictsIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserService userService;

    @Autowired
    private UserGroupStore userGroupStore;

    private String changesetId;
    private UUID root;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void startAChangeset() {
        discardOpenChangesets();
        root = userGroupStore.findUserGroupByName("everyone").orElseThrow().id();
        changesetId = (String) asAdmin(webTestClient.post().uri("/api/changesets").bodyValue(Map.of("name", "Group conflicts test")))
                .exchange().expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody().get("id");
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenChangesets() {
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) asAdmin(webTestClient.get().uri("/api/changesets"))
                .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();
        for (var changeset : open) {
            asAdmin(webTestClient.post().uri("/api/changesets/" + changeset.get("id") + "/discard")).exchange().expectStatus().isOk();
        }
    }

    // --- Helpers ---

    private WebTestClient.RequestHeadersSpec<?> asAdmin(WebTestClient.RequestHeadersSpec<?> request) {
        return request.header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
    }

    private String changeset() {
        return "/api/changesets/" + changesetId + "/admin";
    }

    private static String unique(String name) {
        return name + "-" + UUID.randomUUID();
    }

    private UUID liveGroup(String name, UUID parent) {
        return userService.createUserGroup(name, parent).id();
    }

    private UserGroupRecord live(UUID group) {
        return userGroupStore.findUserGroupById(group).orElseThrow();
    }

    private UUID freshUser() {
        return userService.createUser("Conflicts User", unique("conflicts") + "@example.com", false).id();
    }

    @SuppressWarnings("unchecked")
    private UUID createInChangeset(String name, UUID parent) {
        Map<String, Object> created = asAdmin(webTestClient.post().uri(changeset() + "/user-groups").bodyValue(Map.of("name", name, "parentUserGroupId", parent)))
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return UUID.fromString((String) created.get("id"));
    }

    // The group as the changeset has it, with its version (the changes list has it for a group live has deleted).
    @SuppressWarnings("unchecked")
    private Map<String, Object> read(UUID group) {
        for (String list : List.of("/user-groups", "/user-groups/deleted")) {
            List<Map<String, Object>> groups = (List<Map<String, Object>>) (List<?>) asAdmin(webTestClient.get().uri(changeset() + list))
                    .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();
            var found = groups.stream().filter(g -> g.get("id").equals(group.toString())).findFirst();
            if (found.isPresent()) return found.get();
        }
        var change = groupChange(group);
        return Map.of("version", change == null ? "l0" : change.get("version"), "parentIds", List.of());
    }

    private String version(UUID group) {
        return (String) read(group).get("version");
    }

    // Saves the group's name and parent together, as read, with one of them changed, from the version it was read at.
    @SuppressWarnings("unchecked")
    private WebTestClient.ResponseSpec save(UUID group, String name, UUID parent, String version) {
        Map<String, Object> read = read(group);
        Map<String, Object> body = new HashMap<>();
        body.put("name", name != null ? name : read.get("name"));
        body.put("parentUserGroupId", parent != null ? parent : ((List<String>) read.get("parentIds")).getFirst());
        body.put("version", version);
        return asAdmin(webTestClient.put().uri(changeset() + "/user-groups/" + group).bodyValue(body)).exchange();
    }

    private void rename(UUID group, String name) {
        save(group, name, null, version(group)).expectStatus().isOk();
    }

    private void move(UUID group, UUID parent) {
        save(group, null, parent, version(group)).expectStatus().isOk();
    }

    private void delete(UUID group) {
        asAdmin(webTestClient.method(org.springframework.http.HttpMethod.DELETE).uri(changeset() + "/user-groups/" + group + "?force=true")
                .bodyValue(Map.of("version", version(group)))).exchange().expectStatus().isOk();
    }

    private WebTestClient.ResponseSpec addMember(UUID group, UUID user, String version) {
        return asAdmin(webTestClient.post().uri(changeset() + "/user-groups/" + group + "/members").bodyValue(Map.of("userId", user, "version", version)))
                .exchange();
    }

    private void addMember(UUID group, UUID user) {
        addMember(group, user, version(group)).expectStatus().isOk();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> changes() {
        return asAdmin(webTestClient.get().uri("/api/changesets/" + changesetId + "/changes")).exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> groupChange(UUID group) {
        return ((List<Map<String, Object>>) changes().get("groups")).stream().filter(c -> c.get("groupId").equals(group.toString()))
                .findFirst().orElse(null);
    }

    /** The reasons a group change needs reconciling. */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> reasons(UUID group) {
        var change = groupChange(group);
        return change == null ? List.of() : (List<Map<String, Object>>) change.get("reconcile");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> onlyReason(UUID group) {
        assertThat(reasons(group)).hasSize(1);
        return reasons(group).getFirst();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> membershipReasons(UUID group, UUID user) {
        return ((List<Map<String, Object>>) changes().get("memberships")).stream()
                .filter(m -> m.get("groupId").equals(group.toString()) && m.get("userId").equals(user.toString()))
                .findFirst().map(m -> (List<Map<String, Object>>) m.get("reconcile")).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private List<String> noticeKeys() {
        return ((List<Map<String, Object>>) changes().get("notices")).stream()
                .map(n -> (String) ((Map<String, Object>) n.get("latest")).get("elementKey")).toList();
    }

    // Settles one of the group's reasons (`field` null: the group as a whole), with its version.
    private WebTestClient.ResponseSpec reconcile(UUID group, String field, String resolution) {
        Map<String, Object> body = new HashMap<>();
        body.put("groupId", group);
        body.put("field", field);
        body.put("resolution", resolution);
        body.put("version", version(group));
        return asAdmin(webTestClient.post().uri("/api/changesets/" + changesetId + "/reconcile").bodyValue(body)).exchange();
    }

    private void settle(UUID group, String field, String resolution) {
        reconcile(group, field, resolution).expectStatus().isOk();
    }

    private void apply() {
        asAdmin(webTestClient.post().uri("/api/changesets/" + changesetId + "/apply")).exchange().expectStatus().isOk();
    }

    @SuppressWarnings("unchecked")
    private String applyRefused() {
        return (String) asAdmin(webTestClient.post().uri("/api/changesets/" + changesetId + "/apply")).exchange().expectStatus().isEqualTo(409)
                .expectBody(Map.class).returnResult().getResponseBody().get("message");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> side(Map<String, Object> reason, String which) {
        return (Map<String, Object>) reason.get(which);
    }

    // --- The P1/P2/P3 example: both sides moved A ---

    private record Moves(UUID a, UUID p1, UUID p2, UUID p3) {}

    // A under P1; the changeset moves A to P2; then live moves it to P3.
    private Moves bothMoveA() {
        UUID p1 = liveGroup(unique("P1"), root);
        UUID p2 = liveGroup(unique("P2"), root);
        UUID p3 = liveGroup(unique("P3"), root);
        UUID a = liveGroup(unique("A"), p1);
        move(a, p2);
        userService.setParent(a, p3);
        return new Moves(a, p1, p2, p3);
    }

    // A group reconciles whole (docs/ntrloc-changesets-plan.md Phase 4): live changing it at all since the changeset's
    // change is one conflict about the group, keep or take live's.
    @Test
    void liveMovingAGroupTheChangesetMoved_isAConflict_aboutTheWholeGroup() {
        var m = bothMoveA();

        var reason = onlyReason(m.a());
        assertThat(reason).containsEntry("kind", "CONFLICT").containsEntry("field", null).containsEntry("choices", List.of("KEEP", "USE_LIVE"));
        assertThat(side(reason, "live")).containsEntry("id", m.a().toString());
        assertThat(applyRefused()).isEqualTo("1 change needs reconciling with live before the changeset can be applied");
    }

    // The example behind reconciling whole: the changeset adds Pat to A while live moves A under C, so Pat would get C's
    // roles through A. Not a clash of fields, but a conflict all the same.
    @Test
    void aMemberAddedToAGroupLiveMoved_isAConflict() {
        UUID a = liveGroup(unique("A"), root);
        UUID c = liveGroup(unique("C"), root);
        UUID pat = freshUser();
        addMember(a, pat);

        userService.setParent(a, c);

        assertThat(onlyReason(a)).containsEntry("kind", "CONFLICT");
        applyRefused();
        settle(a, null, "KEEP");
        apply();
        assertThat(live(a).parentId()).isEqualTo(c);
        assertThat(userGroupStore.listUserGroupMembers(a)).extracting(u -> u.id()).contains(pat);
    }

    // --- Versions: a group, its members included, is one element ---

    @Test
    void twoChangesToTheSameGroup_fromTheSameVersion_clash_butChangesToDifferentGroupsDont() {
        UUID a = liveGroup(unique("A"), root);
        UUID b = liveGroup(unique("B"), root);
        String version = version(a);

        addMember(a, freshUser(), version).expectStatus().isOk();
        save(a, null, liveGroup(unique("C"), root), version).expectStatus().isEqualTo(409);
        rename(b, unique("B2"));
    }

    @Test
    void keepingTheChangesetsMove_movesTheGroupFromWhereLiveHasIt() {
        var m = bothMoveA();

        settle(m.a(), null, "KEEP");

        assertThat(reasons(m.a())).isEmpty();
        apply();
        assertThat(live(m.a()).parentId()).isEqualTo(m.p2());
    }

    @Test
    void preservingLivesMove_dropsTheChangesets() {
        var m = bothMoveA();

        settle(m.a(), null, "USE_LIVE");

        assertThat(groupChange(m.a())).isNull();
        apply();
        assertThat(live(m.a()).parentId()).isEqualTo(m.p3());
    }

    // Changing it again doesn't settle it: live's change hasn't been looked at. Keeping does.
    @Test
    void changingTheGroupAgainInTheChangeset_leavesTheConflict_untilItsKept() {
        var m = bothMoveA();
        UUID p4 = liveGroup(unique("P4"), root);

        move(m.a(), p4);

        assertThat(onlyReason(m.a())).containsEntry("kind", "CONFLICT");
        settle(m.a(), null, "KEEP");
        apply();
        assertThat(live(m.a()).parentId()).isEqualTo(p4);
    }

    @Test
    void settlingAConflict_acknowledgesTheLiveChangeBehindIt() {
        var m = bothMoveA();
        String key = "group:" + m.a();

        // While the conflict stands, live's move is shown with it, not as a notice of its own.
        assertThat(noticeKeys()).doesNotContain(key);
        @SuppressWarnings("unchecked")
        var behind = (List<Map<String, Object>>) onlyReason(m.a()).get("liveChanges");
        assertThat(behind).singleElement().satisfies(n -> assertThat(n.get("latest")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("kind", "group.moved").containsEntry("elementKey", key));

        settle(m.a(), null, "KEEP");

        assertThat(noticeKeys()).doesNotContain(key);
    }

    // --- Not conflicts ---

    @Test
    void liveMakingTheSameMove_leavesTheChangesetsRedundant() {
        UUID p2 = liveGroup(unique("P2"), root);
        UUID a = liveGroup(unique("A"), liveGroup(unique("P1"), root));
        move(a, p2);

        userService.setParent(a, p2);

        assertThat(groupChange(a)).isNull();
    }

    // Live changed the group, even if it ended where it started: a conflict, as the group reconciles whole.
    @Test
    void liveMovingTheGroupAwayAndBack_isStillAConflict() {
        UUID p1 = liveGroup(unique("P1"), root);
        UUID p2 = liveGroup(unique("P2"), root);
        UUID a = liveGroup(unique("A"), p1);
        move(a, p2);

        userService.setParent(a, liveGroup(unique("P3"), root));
        userService.setParent(a, p1);

        assertThat(onlyReason(a)).containsEntry("kind", "CONFLICT");
    }

    // --- No longer valid ---

    @Test
    void liveDeletingTheNewParent_leavesTheMoveNoLongerValid_untilAnotherParentIsChosen() {
        UUID p1 = liveGroup(unique("P1"), root);
        UUID p2 = liveGroup(unique("P2"), root);
        UUID a = liveGroup(unique("A"), p1);
        move(a, p2);
        String p2Name = live(p2).name();

        userService.deleteUserGroup(p2, false);

        var reason = onlyReason(a);
        assertThat(reason).containsEntry("kind", "PARENT_GONE").containsEntry("field", "parent").containsEntry("choices", List.of("ABANDON"));
        assertThat(side(reason, "changeset")).containsEntry("id", p2.toString()).containsEntry("name", p2Name);
        reconcile(a, "parent", "KEEP").expectStatus().isEqualTo(409);
        applyRefused();

        UUID p3 = liveGroup(unique("P3"), root);
        move(a, p3);
        apply();
        assertThat(live(a).parentId()).isEqualTo(p3);
    }

    @Test
    void liveDeletingTheGroup_leavesAnOrphan_thatCanOnlyBeDropped() {
        UUID a = liveGroup(unique("A"), root);
        move(a, liveGroup(unique("P2"), root));

        userService.deleteUserGroup(a, false);

        assertThat(onlyReason(a)).containsEntry("kind", "GROUP_GONE").containsEntry("choices", List.of("USE_LIVE"));
        settle(a, null, "USE_LIVE");
        assertThat(groupChange(a)).isNull();
        apply();
    }

    @Test
    void liveMovingTheNewParentUnderTheGroup_makesACycle_thatCanBeAbandoned() {
        UUID a = liveGroup(unique("A"), root);
        UUID p2 = liveGroup(unique("P2"), root);
        move(a, p2);

        userService.setParent(p2, a);

        assertThat(onlyReason(a)).containsEntry("kind", "CYCLE").containsEntry("field", "parent");
        settle(a, "parent", "ABANDON");
        assertThat(groupChange(a)).isNull();
        apply();
        assertThat(live(p2).parentId()).isEqualTo(a);
    }

    @Test
    void aNameLiveHasSinceTaken_canBeChangedInTheChangeset() {
        UUID g = liveGroup(unique("G"), root);
        String wanted = unique("wanted");
        rename(g, wanted);

        UUID taker = liveGroup(wanted, root);

        var reason = onlyReason(g);
        assertThat(reason).containsEntry("kind", "NAME_TAKEN").containsEntry("field", "name");
        assertThat(side(reason, "live")).containsEntry("id", taker.toString());
        String other = unique("other");
        rename(g, other);
        apply();
        assertThat(live(g).name()).isEqualTo(other);
    }

    @Test
    void aNewGroupWhoseNameLiveHasTaken_canBeAbandoned_withItsSubgroups() {
        String wanted = unique("new");
        UUID created = createInChangeset(wanted, root);
        UUID below = createInChangeset(unique("below"), created);

        liveGroup(wanted, root);

        assertThat(onlyReason(created)).containsEntry("kind", "NAME_TAKEN").containsEntry("field", "created");
        settle(created, "created", "ABANDON");
        assertThat(groupChange(created)).isNull();
        assertThat(groupChange(below)).isNull();
        apply();
    }

    @Test
    void aNewGroupWhoseParentLiveDeleted_isNoLongerValid() {
        UUID parent = liveGroup(unique("parent"), root);
        UUID created = createInChangeset(unique("new"), parent);

        userService.deleteUserGroup(parent, false);

        assertThat(onlyReason(created)).containsEntry("kind", "PARENT_GONE").containsEntry("field", "created");
        move(created, root);
        assertThat(reasons(created)).isEmpty();
        apply();
        assertThat(live(created).parentId()).isEqualTo(root);
    }

    // --- Both sides renamed ---

    @Test
    void bothSidesRenamingAGroup_isAConflict_andKeepingTheChangesetsNameAppliesIt() {
        String start = unique("start");
        UUID g = liveGroup(start, root);
        String changeseted = unique("changeseted");
        rename(g, changeseted);
        String livesName = unique("lives");

        userService.renameUserGroup(g, livesName);

        var reason = onlyReason(g);
        assertThat(reason).containsEntry("kind", "CONFLICT");
        assertThat(side(reason, "live")).containsEntry("name", livesName);
        assertThat(start).isNotEqualTo(livesName);
        settle(g, null, "KEEP");
        apply();
        assertThat(live(g).name()).isEqualTo(changeseted);
    }

    @Test
    void aGroupLiveRenamedAndMoved_isOneConflict_andPreservingLiveDropsAllTheChangesetsChanges() {
        var m = bothMoveA();
        rename(m.a(), unique("changeseted"));
        addMember(m.a(), freshUser());
        userService.renameUserGroup(m.a(), unique("lives"));

        assertThat(onlyReason(m.a())).containsEntry("kind", "CONFLICT");
        settle(m.a(), null, "USE_LIVE");
        assertThat(groupChange(m.a())).isNull();
        assertThat((List<?>) changes().get("memberships")).isEmpty();
    }

    // --- A group the changeset deletes ---

    @Test
    void liveRenamingAGroupTheChangesetDeletes_isAConflict_keptByDeletingIt() {
        UUID g = liveGroup(unique("doomed"), root);
        delete(g);

        userService.renameUserGroup(g, unique("renamed-in-live"));

        assertThat(onlyReason(g)).containsEntry("kind", "CONFLICT").containsEntry("choices", List.of("KEEP", "USE_LIVE"));
        settle(g, null, "KEEP");
        assertThat(reasons(g)).isEmpty();
        apply();
        assertThat(userGroupStore.findUserGroupById(g)).isEmpty();
    }

    @Test
    void liveAddingAMemberToAGroupTheChangesetDeletes_isAConflict_preservedByRestoringIt() {
        UUID g = liveGroup(unique("doomed"), root);
        delete(g);

        userService.addMember(freshUser(), g);

        assertThat(onlyReason(g)).containsEntry("kind", "CONFLICT");
        settle(g, null, "USE_LIVE");
        assertThat(groupChange(g)).isNull();
        apply();
        assertThat(userGroupStore.findUserGroupById(g)).isPresent();
    }

    @Test
    void liveAddingASubgroupUnderAGroupTheChangesetDeletes_isAConflict_settledByDeletingItToo() {
        UUID g = liveGroup(unique("doomed"), root);
        delete(g);

        UUID sub = liveGroup(unique("new-in-live"), g);

        var reason = onlyReason(g);
        assertThat(reason).containsEntry("kind", "NEW_SUBGROUPS").containsEntry("choices", List.of("DELETE_SUBGROUPS", "USE_LIVE"));
        assertThat(reason.get("groups")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .singleElement().asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP).containsEntry("id", sub.toString());
        applyRefused();

        settle(g, "deleted", "DELETE_SUBGROUPS");
        assertThat(reasons(g)).isEmpty();
        apply();
        assertThat(userGroupStore.findUserGroupById(g)).isEmpty();
        assertThat(userGroupStore.findUserGroupById(sub)).isEmpty();
    }

    @Test
    void preservingLivesNewSubgroup_restoresTheDeletedGroupsAboveIt() {
        UUID top = liveGroup(unique("top"), root);
        UUID middle = liveGroup(unique("middle"), top);
        delete(top);

        UUID sub = liveGroup(unique("new-in-live"), middle);

        settle(middle, "deleted", "USE_LIVE");

        assertThat(groupChange(top)).isNull();
        assertThat(groupChange(middle)).isNull();
        apply();
        assertThat(live(sub).parentId()).isEqualTo(middle);
        assertThat(live(middle).parentId()).isEqualTo(top);
    }

    // --- Memberships ---

    @Test
    void addingAUserLiveDeleted_isAnOrphan_droppedByPreservingLive() {
        UUID g = liveGroup(unique("team"), root);
        UUID user = freshUser();
        addMember(g, user);

        userService.deleteUser(user);

        assertThat(membershipReasons(g, user)).singleElement().satisfies(r -> assertThat(r).containsEntry("kind", "USER_GONE"));
        applyRefused();
        asAdmin(webTestClient.post().uri("/api/changesets/" + changesetId + "/reconcile")
                .bodyValue(Map.of("groupId", g, "userId", user, "resolution", "USE_LIVE", "version", version(g)))).exchange().expectStatus().isOk();
        apply();
    }

    @Test
    void addingToAGroupLiveDeleted_isAnOrphan() {
        UUID g = liveGroup(unique("team"), root);
        UUID user = freshUser();
        addMember(g, user);

        userService.deleteUserGroup(g, false);

        assertThat(membershipReasons(g, user)).singleElement().satisfies(r -> assertThat(r).containsEntry("kind", "GROUP_GONE"));
    }

    // --- Apply ---

    @Test
    void applyingSwappedNames_andANameFreedByADelete_succeeds() {
        String nameA = unique("A");
        String nameB = unique("B");
        String nameC = unique("C");
        UUID a = liveGroup(nameA, root);
        UUID b = liveGroup(nameB, root);
        UUID c = liveGroup(nameC, root);
        String spare = unique("spare");
        rename(b, spare);
        rename(a, nameB);
        rename(b, nameA);
        delete(c);
        rename(liveGroup(unique("D"), root), nameC);

        apply();

        assertThat(live(a).name()).isEqualTo(nameB);
        assertThat(live(b).name()).isEqualTo(nameA);
        assertThat(userGroupStore.findUserGroupByName(nameC)).isPresent().get().extracting(UserGroupRecord::id).isNotEqualTo(c);
    }

    @Test
    void aChoiceTheItemDoesntOffer_isRefused() {
        var m = bothMoveA();

        reconcile(m.a(), null, "DELETE_SUBGROUPS").expectStatus().isEqualTo(409);
        reconcile(m.a(), "name", "KEEP").expectStatus().isEqualTo(409);
    }
}
