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
import org.ntrloc.graph.configuration.access.grant.Permission;
import org.ntrloc.graph.configuration.changelog.ChangeEntries.Entry;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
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

// The changeset changelog (docs/ntrloc-system-model-notes.md §13.6): what happens in a changeset, who did it and
// when -- in its own table, so nothing done in a changeset reaches live's log until it's applied, and then
// live's entries say which changeset they came from.
class ChangesetChangeLogIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String INVITED = "alice@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private ChangesetChangeLog changesetLog;

    @Autowired
    private ChangeLog changeLog;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    private UUID changesetId;
    private UUID group;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void startAChangeset() {
        discardOpenChangesets();
        changesetId = UUID.fromString((String) post("/api/changesets", Map.of("name", "Changeset log test")).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id"));
        group = userGroupStore.createUserGroup("changeset-log-" + UUID.randomUUID()).id();
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenChangesets() {
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/changesets")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var changeset : open) post("/api/changesets/" + changeset.get("id") + "/discard", null).expectStatus().isOk();
    }

    private WebTestClient.ResponseSpec post(String uri, Object body) {
        var request = webTestClient.post().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
        return body == null ? request.exchange() : request.bodyValue(body).exchange();
    }

    // A change made in the changeset: a new group (grants aren't changeseted, docs/ntrloc-roles-plan.md A.4).
    private void groupMadeInChangeset(String name) {
        UUID everyone = userGroupStore.findUserGroupByName("everyone").orElseThrow().id();
        post("/api/changesets/" + changesetId + "/admin/user-groups", Map.of("name", name, "parentUserGroupId", everyone)).expectStatus().is2xxSuccessful();
    }

    private List<String> kinds() {
        return changesetLog.entries(changesetId).stream().map(Entry::kind).toList();
    }

    @Test
    void startingAChangeset_isItsFirstEntry_byWhoStartedIt() {
        assertThat(changesetLog.entries(changesetId)).singleElement().satisfies(e -> {
            assertThat(e.kind()).isEqualTo("changeset.started");
            assertThat(e.actorName()).isEqualTo("Root (admin)");
            assertThat(e.after()).containsEntry("name", "Changeset log test");
        });
    }

    @Test
    void workInAChangeset_leavesLivesLogAlone() {
        long before = changeLog.latestPosition();

        groupMadeInChangeset("changeset-log-" + UUID.randomUUID());

        assertThat(changeLog.entriesAfter(before)).isEmpty();
    }

    @Test
    void applying_logsItInTheChangeset_andLivesEntriesSayWhichChangesetTheyCameFrom() {
        groupMadeInChangeset("changeset-log-" + UUID.randomUUID());
        long before = changeLog.latestPosition();

        post("/api/changesets/" + changesetId + "/apply", null).expectStatus().isOk();

        assertThat(changeLog.entriesAfter(before)).singleElement().satisfies(e -> {
            assertThat(e.kind()).isEqualTo("group.created");
            assertThat(e.actorName()).isEqualTo("Root (admin)");
            assertThat(e.source()).isEqualTo("changeset 'Changeset log test'");
        });
        assertThat(changesetLog.entries(changesetId).getLast()).satisfies(e -> {
            assertThat(e.kind()).isEqualTo("changeset.applied");
        });
    }

    @Test
    void discarding_isLogged() {
        post("/api/changesets/" + changesetId + "/discard", null).expectStatus().isOk();

        assertThat(kinds()).containsExactly("changeset.started", "changeset.discarded");
    }

    @Test
    void onlyAdminsReadTheLog() {
        webTestClient.get().uri("/api/changesets/" + changesetId + "/log").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(INVITED))
                .exchange().expectStatus().isNotFound();
        webTestClient.get().uri("/api/changesets/" + changesetId + "/log").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$[0].kind").isEqualTo("changeset.started");
    }
}
