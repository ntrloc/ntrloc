/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// A sandbox owns the changeset attached to it (docs/ntrloc-changesets-plan.md step 5.2): while attached, the
// changeset is worked on only through the sandbox (/api/sandbox/{id}/changeset/...); live can read it but not change,
// apply or discard it. Closing the sandbox detaches it, back to live. One sandbox per changeset.
class AttachedChangesetIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String INVITED = "alice@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    private UUID everyone;
    private String changesetId;

    @BeforeEach
    void aChangesetStartedInLive() {
        cleanUp();
        everyone = userGroupStore.findUserGroupByName("everyone").orElseThrow().id();
        changesetId = idIn(post("/api/changesets", Map.of("name", "Attached test")).expectStatus().isCreated());
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void cleanUp() {
        for (var sandbox : list("/api/sandbox")) post("/api/sandbox/" + sandbox.get("id") + "/close", Map.of()).expectStatus().isOk();
        for (var changeset : list("/api/changesets")) post("/api/changesets/" + changeset.get("id") + "/discard", Map.of()).expectStatus().isOk();
    }

    @Test
    void attachedToASandbox_theChangesetIsChangedThere_andOnlyReadFromLive() {
        String sandboxId = startSandbox("Trying it", changesetId);

        post("/api/changesets/" + changesetId + "/admin/user-groups", newGroup("From live")).expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.message").isEqualTo("\"Attached test\" is attached to sandbox \"Trying it\": change it there");
        post("/api/sandbox/" + sandboxId + "/changeset/admin/user-groups", newGroup("In the sandbox")).expectStatus().is2xxSuccessful();

        assertThat(groupNames("/api/changesets/" + changesetId)).contains("In the sandbox").doesNotContain("From live");
        assertThat(groupNames("/api/sandbox/" + sandboxId + "/changeset")).contains("In the sandbox");
        get("/api/changesets").expectStatus().isOk().expectBody()
                .jsonPath("$[0].sandbox.id").isEqualTo(sandboxId).jsonPath("$[0].sandbox.name").isEqualTo("Trying it");
    }

    @Test
    void attachedToASandbox_theChangesetIsntApplied_fromThereOrFromLive() {
        String sandboxId = startSandbox("Trying it", changesetId);

        post("/api/sandbox/" + sandboxId + "/changeset/apply", Map.of()).expectStatus().isEqualTo(409).expectBody().jsonPath("$.message")
                .isEqualTo("\"Attached test\" is attached to sandbox \"Trying it\": close the sandbox, then apply it from live");
        post("/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isEqualTo(409);
        post("/api/changesets/" + changesetId + "/discard", Map.of()).expectStatus().isEqualTo(409);
    }

    @Test
    void closingTheSandbox_detachesTheChangeset_backToLive() {
        String sandboxId = startSandbox("Trying it", changesetId);
        post("/api/sandbox/" + sandboxId + "/changeset/admin/user-groups", newGroup("Tested")).expectStatus().is2xxSuccessful();

        post("/api/sandbox/" + sandboxId + "/close", Map.of()).expectStatus().isOk();

        get("/api/sandbox/" + sandboxId + "/changeset").expectStatus().isNotFound();
        get("/api/changesets").expectStatus().isOk().expectBody().jsonPath("$[0].sandbox").isEmpty();
        post("/api/changesets/" + changesetId + "/admin/user-groups", newGroup("After testing")).expectStatus().is2xxSuccessful();
        post("/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isOk();
        assertThat(userGroupStore.findUserGroupByName("Tested")).isPresent();
    }

    @Test
    void aSandboxStartedEmpty_takesTheChangesetAttachedToIt_once() {
        String sandboxId = startSandbox("Empty", null);
        get("/api/sandbox/" + sandboxId + "/changeset").expectStatus().isNotFound();

        put("/api/sandbox/" + sandboxId + "/changeset", Map.of("changesetId", changesetId)).expectStatus().isOk()
                .expectBody().jsonPath("$.changesetId").isEqualTo(changesetId);

        get("/api/sandbox/" + sandboxId + "/changeset").expectStatus().isOk().expectBody().jsonPath("$.id").isEqualTo(changesetId);
        post("/api/changesets/" + changesetId + "/admin/user-groups", newGroup("From live")).expectStatus().isEqualTo(409);
        put("/api/sandbox/" + sandboxId + "/changeset", Map.of("changesetId", changesetId)).expectStatus().isEqualTo(409);
    }

    @Test
    void aChangeset_isAttachedToOneSandboxAtATime() {
        startSandbox("First", changesetId);

        post("/api/sandbox", Map.of("name", "Second", "changesetId", changesetId)).expectStatus().isEqualTo(409).expectBody()
                .jsonPath("$.message").isEqualTo("\"Attached test\" is attached to sandbox \"First\" already");
        String empty = startSandbox("Empty", null);
        put("/api/sandbox/" + empty + "/changeset", Map.of("changesetId", changesetId)).expectStatus().isEqualTo(409);
    }

    @Test
    void discardedFromItsSandbox_theChangesetLeavesTheSandboxShowingLive() {
        String sandboxId = startSandbox("Trying it", changesetId);

        post("/api/sandbox/" + sandboxId + "/changeset/discard", Map.of()).expectStatus().isOk();

        get("/api/sandbox/" + sandboxId).expectStatus().isOk().expectBody().jsonPath("$.changesetId").isEmpty();
        get("/api/sandbox/" + sandboxId + "/changeset").expectStatus().isNotFound();
        assertThat(list("/api/changesets")).isEmpty();
    }

    // Invited users work in the sandbox; its changeset stays the admins'.
    @Test
    void aParticipant_cantReachTheChangesetThroughTheSandbox() {
        String sandboxId = startSandbox("Trying it", changesetId);
        post("/api/sandbox/" + sandboxId + "/participants", Map.of("userId", userStore.findUserByEmail(INVITED).orElseThrow().id()))
                .expectStatus().isNoContent();

        webTestClient.get().uri("/api/sandbox/" + sandboxId + "/changeset").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(INVITED)).exchange()
                .expectStatus().isNotFound();
    }

    private Map<String, Object> newGroup(String name) {
        return Map.of("name", name, "parentUserGroupId", everyone);
    }

    private List<String> groupNames(String changeset) {
        return list(changeset + "/admin/user-groups").stream().map(g -> (String) g.get("name")).toList();
    }

    private String startSandbox(String name, String changeset) {
        Map<String, Object> body = changeset == null ? Map.of("name", name) : Map.of("name", name, "changesetId", changeset);
        return idIn(post("/api/sandbox", body).expectStatus().isCreated());
    }

    @SuppressWarnings("unchecked")
    private static String idIn(WebTestClient.ResponseSpec response) {
        return (String) response.expectBody(Map.class).returnResult().getResponseBody().get("id");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(String uri) {
        return (List<Map<String, Object>>) (List<?>) get(uri).expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();
    }

    private WebTestClient.ResponseSpec get(String uri) {
        return webTestClient.get().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange();
    }

    private WebTestClient.ResponseSpec post(String uri, Object body) {
        return webTestClient.post().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).bodyValue(body).exchange();
    }

    private WebTestClient.ResponseSpec put(String uri, Object body) {
        return webTestClient.put().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).bodyValue(body).exchange();
    }
}
