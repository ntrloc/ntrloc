/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.grant.Permission;
import org.ntrloc.graph.security.identity.user.UserService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Live changes a changeset is told about (docs/ntrloc-system-model-notes.md §13.6): everything changed in live
// since the changeset started, one notice per element (its latest change), each acknowledged on its own, and
// never in the way of applying.
class ChangesetNoticesIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String INVITED = "alice@example.com";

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
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private ChangesetChangeLog changesetLog;

    private UUID changesetId;
    private UUID a;
    private UUID b;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void twoGroupsThenAChangeset() {
        discardOpenChangesets();
        a = group("a");
        b = group("b");
        changesetId = UUID.fromString((String) post("/api/changesets", Map.of("name", "Notices test"), ADMIN).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id"));
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenChangesets() {
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/changesets")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var changeset : open) post("/api/changesets/" + changeset.get("id") + "/discard", null, ADMIN).expectStatus().isOk();
    }

    private WebTestClient.ResponseSpec post(String uri, Object body, String as) {
        var request = webTestClient.post().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(as));
        return body == null ? request.exchange() : request.bodyValue(body).exchange();
    }

    private UUID root() {
        return userGroupStore.findUserGroupByName("everyone").orElseThrow().id();
    }

    private UUID group(String name) {
        return userService.createUserGroup(name + "-" + UUID.randomUUID(), root()).id();
    }

    // The changeset's open notices, as returned by /changes.
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> notices() {
        Map<String, Object> body = webTestClient.get().uri("/api/changesets/" + changesetId + "/changes").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return (List<Map<String, Object>>) body.get("notices");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> latest(Map<String, Object> notice) {
        return (Map<String, Object>) notice.get("latest");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> after(Map<String, Object> notice) {
        return (Map<String, Object>) latest(notice).get("after");
    }

    private List<String> openElements() {
        return notices().stream().map(n -> (String) latest(n).get("elementKey")).toList();
    }

    private void acknowledge(Map<String, Object> notice) {
        post("/api/changesets/" + changesetId + "/acknowledge", Map.of("elementKey", latest(notice).get("elementKey"), "seq", latest(notice).get("seq")), ADMIN)
                .expectStatus().isNoContent();
    }

    @Test
    void aNewChangeset_hasNothingToHear_evenAboutWhatHappenedBeforeItStarted() {
        assertThat(notices()).isEmpty();
    }

    // The example that started it (notes §13.6): no changes in the changeset yet, and a group moves in live.
    @Test
    void aGroupMovedInLive_isANotice_sayingWhereFromAndTo() {
        userService.setParent(a, b);

        assertThat(notices()).singleElement().satisfies(n -> {
            assertThat(latest(n)).containsEntry("kind", "group.moved").containsEntry("elementKey", "group:" + a);
            assertThat(after(n)).containsEntry("parentId", b.toString());
            assertThat(n).containsEntry("changes", 1);
        });
    }

    @Test
    void repeatedChanges_areOneNotice_showingTheLatest_andHowManyThereWere() {
        UUID c = group("c");
        userService.setParent(a, b);
        userService.setParent(a, c);

        assertThat(notices()).filteredOn(n -> latest(n).get("elementKey").equals("group:" + a)).singleElement().satisfies(n -> {
            assertThat(after(n)).containsEntry("parentId", c.toString());
            assertThat(n).containsEntry("changes", 2);
        });
    }

    @Test
    void eachNoticeIsAcknowledgedOnItsOwn_andALaterChangeOpensItAgain() {
        userService.setParent(a, b);
        userService.renameUserGroup(b, "renamed-" + b);
        var moved = notices().stream().filter(n -> latest(n).get("elementKey").equals("group:" + a)).findFirst().orElseThrow();

        acknowledge(moved);

        assertThat(openElements()).containsExactly("group:" + b);

        userService.setParent(a, root());
        assertThat(openElements()).containsExactlyInAnyOrder("group:" + a, "group:" + b);
        assertThat(notices()).filteredOn(n -> latest(n).get("elementKey").equals("group:" + a)).singleElement()
                .satisfies(n -> assertThat(n).containsEntry("changes", 1));
    }

    @Test
    void membershipsAndRoles_areNoticesToo() {
        UUID user = userService.createUser("Joiner", "joiner-" + UUID.randomUUID() + "@example.com", false).id();
        userService.addMember(user, a);
        roles.creator(fixture.productTypeId()).grantToGroup(b);

        assertThat(notices()).extracting(n -> (String) latest(n).get("kind"))
                .contains("user.created", "membership.added", "role.assigned");
    }

    @Test
    void acknowledging_isRecordedInTheChangesetsLog_andOnlyAdminsMayDoIt() {
        userService.setParent(a, b);
        var notice = notices().getFirst();

        post("/api/changesets/" + changesetId + "/acknowledge", Map.of("elementKey", latest(notice).get("elementKey"), "seq", latest(notice).get("seq")), INVITED)
                .expectStatus().isNotFound();
        acknowledge(notice);

        assertThat(changesetLog.entries(changesetId).getLast().kind()).isEqualTo("notice.acknowledged");
    }

    @Test
    void openNotices_neverStopTheChangesetBeingApplied() {
        userService.setParent(a, b);

        post("/api/changesets/" + changesetId + "/apply", null, ADMIN).expectStatus().isOk();
    }
}
