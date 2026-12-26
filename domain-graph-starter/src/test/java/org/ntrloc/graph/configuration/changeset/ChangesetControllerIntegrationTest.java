/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The changeset registry's API. Each test starts and ends with none open. */
class ChangesetControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @BeforeEach
    @AfterEach
    void discardOpenChangesets() {
        for (var changeset : listAs(ADMIN)) {
            post("/api/changesets/" + changeset.get("id") + "/discard", ADMIN, Map.of()).expectStatus().isOk();
        }
    }

    private WebTestClient.ResponseSpec post(String uri, String as, Object body) {
        return webTestClient.post().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(as)).bodyValue(body).exchange();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> listAs(String email) {
        return (List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/changesets")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .exchange().expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> start(String name) {
        return post("/api/changesets", ADMIN, Map.of("name", name)).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody();
    }


    @Test
    @SuppressWarnings("unchecked")
    void anAdminStartsAChangeset_andSeesItListed() {
        var changeset = start("Q3 access review");

        assertThat(changeset.get("status")).isEqualTo("OPEN");
        assertThat(((Map<String, Object>) changeset.get("createdBy")).get("displayName")).isEqualTo("Root (admin)");
        assertThat(listAs(ADMIN)).extracting(d -> d.get("id")).containsExactly(changeset.get("id"));
    }

    @Test
    void severalChangesetsMayBeOpen() {
        start("First");

        post("/api/changesets", ADMIN, Map.of("name", "Second")).expectStatus().isCreated();

        assertThat(listAs(ADMIN)).extracting(c -> c.get("name")).containsExactlyInAnyOrder("First", "Second");
    }

    @Test
    void aChangesetNeedsAName() {
        post("/api/changesets", ADMIN, Map.of("name", "  ")).expectStatus().isBadRequest();
    }

    // Changesets are admins' only: a non-admin sees their effect only in a sandbox.
    @Test
    void aNonAdmin_seesNoChangesets() {
        start("Admins only");

        assertThat(listAs("alice@example.com")).isEmpty();
    }

    // Starting one is refused outright; for an existing one a non-admin gets the 404 of one that doesn't exist.
    @Test
    void nonAdmins_cantStartOrDiscard() {
        var changeset = start("Permissions test");

        post("/api/changesets", "alice@example.com", Map.of("name", "Mine")).expectStatus().isForbidden();
        post("/api/changesets/" + changeset.get("id") + "/discard", "alice@example.com", Map.of()).expectStatus().isNotFound();
    }

    @Test
    @SuppressWarnings("unchecked")
    void eachChangeToWhatItHolds_movesTheRevisionOn() {
        var changeset = start("Revision test");
        assertThat(((Number) changeset.get("revision")).longValue()).isZero();
        String anyGroup = (String) ((List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/changesets/" + changeset.get("id") + "/admin/user-groups")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody()).getFirst().get("id");

        post("/api/changesets/" + changeset.get("id") + "/admin/user-groups", ADMIN, Map.of("name", "rev-" + UUID.randomUUID(), "parentUserGroupId", anyGroup))
                .expectStatus().is2xxSuccessful();

        Map<String, Object> after = webTestClient.get().uri("/api/changesets/" + changeset.get("id")).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        assertThat(((Number) after.get("revision")).longValue()).isEqualTo(1);
    }

    @Test
    void aDiscardedChangeset_isGone_andANewOneMayStart() {
        var changeset = start("To discard");

        post("/api/changesets/" + changeset.get("id") + "/discard", ADMIN, Map.of()).expectStatus().isOk();

        assertThat(listAs(ADMIN)).isEmpty();
        post("/api/changesets/" + changeset.get("id") + "/discard", ADMIN, Map.of()).expectStatus().isNotFound();
        start("Next");
    }
}
