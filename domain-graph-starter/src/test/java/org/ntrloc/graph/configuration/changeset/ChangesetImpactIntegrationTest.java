/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// What applying a changeset would do, in access terms (docs/ntrloc-changesets-plan.md Phase 2): each person's gains
// and losses, from their roles and groups in live against the changeset's, and the warnings it adds or clears. Each
// test has one open changeset and two categories on the fixture's product type.
class ChangesetImpactIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String PRODUCT = "CoordinatorTestProduct";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private TestRoles roles;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private CategoryStoreReader categories;

    private String changesetId;
    private UUID trade;
    private UUID education;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void anOpenChangeset() {
        discardOpenChangesets();
        changesetId = (String) post("/api/changesets", Map.of("name", "Impact test")).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        trade = roles.category(fixture.productTypeId());
        education = roles.category(fixture.productTypeId());
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenChangesets() {
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) get("/api/changesets").expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var changeset : open) post("/api/changesets/" + changeset.get("id") + "/discard", Map.of()).expectStatus().isOk();
    }

    @Test
    void widenedRole_isAGain_forWhoeverHoldsIt() {
        UUID pat = person("Pat");
        Role viewer = roles.viewer(fixture.productTypeId()).categories(trade).grantToUser(pat);

        save(viewer.id(), Map.of("categoryIds", List.of(trade, education)));

        assertThat(impactOn(pat)).satisfies(p -> {
            assertThat(p.get("gains")).isEqualTo(List.of("sees " + PRODUCT + " items in '" + name(education) + "'"));
            assertThat(p.get("losses")).asList().isEmpty();
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void unassigningAnEditor_isALoss_ofEverythingItGave() {
        UUID pat = person("Pat");
        Role editor = roles.editor(fixture.productTypeId()).categories(trade).properties(fixture.namePropertyId()).deletes().grantToUser(pat);

        save(editor.id(), Map.of("assignments", List.of()));

        assertThat((List<String>) impactOn(pat).get("losses")).containsExactlyInAnyOrder(
                "sees " + PRODUCT + " items in '" + name(trade) + "'",
                "edits " + PRODUCT + " items in '" + name(trade) + "'",
                "deletes " + PRODUCT + " items in '" + name(trade) + "'",
                "sees a " + PRODUCT + "'s 'name'",
                "edits a " + PRODUCT + "'s 'name'");
    }

    // Groups count as the changeset has them: joining a group there brings its roles.
    @Test
    void joiningAGroup_inTheChangeset_bringsItsRoles() {
        UUID pat = person("Pat");
        UUID readers = userGroupStore.createUserGroup("Impact readers " + UUID.randomUUID()).id();
        roles.viewer(fixture.productTypeId()).categories(trade).grantToGroup(readers);

        post("/api/changesets/" + changesetId + "/admin/user-groups/" + readers + "/members",
                Map.of("userId", pat, "version", groupVersion("/api/changesets/" + changesetId, readers))).expectStatus().isOk();

        assertThat(impactOn(pat).get("gains")).isEqualTo(List.of("sees " + PRODUCT + " items in '" + name(trade) + "'"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aCreatorAssignedSomeoneWhoCantSeeWhatTheyMake_isAWarningAdded() {
        UUID pat = person("Pat");
        Role creator = roles.creator(fixture.productTypeId()).create();

        save(creator.id(), Map.of("assignments", List.of(Map.of("principalType", "USER", "principalId", pat))));

        assertThat((List<String>) impact().get("warningsAdded")).anyMatch(w -> w.startsWith("'" + creator.name() + "': Pat ")
                && w.contains("won't see"));
        assertThat((List<String>) impact().get("warningsCleared")).isEmpty();
    }

    @Test
    void nothingChanged_isNoImpact() {
        person("Pat");

        assertThat(impact().get("people")).asList().isEmpty();
    }

    // --- Helpers ---

    // The group's version as the changeset has it: what a change to it sends back.
    @SuppressWarnings("unchecked")
    private String groupVersion(String changesetUri, UUID group) {
        List<Map<String, Object>> groups = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri(changesetUri + "/admin/user-groups")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk().expectBodyList(Map.class)
                .returnResult().getResponseBody();
        return (String) groups.stream().filter(g -> g.get("id").equals(group.toString())).findFirst().orElseThrow().get("version");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> impactOn(UUID userId) {
        return ((List<Map<String, Object>>) impact().get("people")).stream().filter(p -> p.get("userId").equals(userId.toString()))
                .findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> impact() {
        return get("/api/changesets/" + changesetId + "/impact").expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
    }

    // The role as the changeset has it, with these fields changed, saved whole.
    @SuppressWarnings("unchecked")
    private void save(UUID roleId, Map<String, Object> changes) {
        Map<String, Object> body = new HashMap<>(get("/api/changesets/" + changesetId + "/roles/" + roleId).expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody());
        body.putAll(changes);
        webTestClient.put().uri("/api/changesets/" + changesetId + "/roles/" + roleId).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(body).exchange().expectStatus().isOk();
    }

    private UUID person(String name) {
        return userStore.createUser(name, "impact-" + UUID.randomUUID() + "@example.com", false).id();
    }

    private String name(UUID category) {
        return categories.getCategoryNames(Set.of(category)).get(category);
    }

    private WebTestClient.ResponseSpec get(String uri) {
        return webTestClient.get().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange();
    }

    private WebTestClient.ResponseSpec post(String uri, Object body) {
        return webTestClient.post().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).bodyValue(body).exchange();
    }
}
