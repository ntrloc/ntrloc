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

// What a changeset changes against live (GET /api/changesets/{id}/changes), which the UI marks with modified
// dots. Grants aren't changeseted (docs/ntrloc-roles-plan.md A.4); group and membership changes are covered in
// detail by ChangesetGroupsIntegrationTest.
class ChangesetChangesIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String INVITED = "alice@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private AccessService accessService;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    private UUID changesetId;
    private UUID group;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void startAChangeset() {
        discardOpenChangesets();
        changesetId = UUID.fromString((String) webTestClient.post().uri("/api/changesets").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("name", "Changeset changes test")).exchange().expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id"));
        group = userGroupStore.createUserGroup("changeset-changes-" + UUID.randomUUID()).id();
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

    private WebTestClient.ResponseSpec getChanges(String as) {
        return webTestClient.get().uri("/api/changesets/" + changesetId + "/changes").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(as)).exchange();
    }

    // Everything the changeset changes, by family, as one list of entries.
    private List<Object> changes() {
        Map<String, Object> body = getChanges(ADMIN).expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        List<Object> all = new java.util.ArrayList<>();
        all.addAll((List<?>) body.get("groups"));
        all.addAll((List<?>) body.get("memberships"));
        return all;
    }

    @Test
    void aNewChangesetChangesNothing() {
        assertThat(changes()).isEmpty();
    }

    @Test
    void onlyAdminsSeeTheChanges_aNonAdminFindsNoChangeset() {
        getChanges(INVITED).expectStatus().isNotFound();
    }
}
