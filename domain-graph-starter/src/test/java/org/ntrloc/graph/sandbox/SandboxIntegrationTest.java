package org.ntrloc.graph.sandbox;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// The sandbox registry, and who gets into a sandbox (docs/ntrloc-changesets-plan.md step 0.3): admins and its
// participants; everyone else gets the same 404 as for a sandbox that doesn't exist. Each test has one sandbox,
// showing an open changeset, with Alice invited.
class SandboxIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String INVITED = "alice@example.com";
    private static final String UNINVITED = "bob@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    private String changesetId;
    private String sandboxId;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void aSandboxShowingAChangeset_withAliceInvited() {
        discardOpenChangesets();
        changesetId = (String) post("/api/changesets", ADMIN, Map.of("name", "Sandbox test")).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        sandboxId = (String) post("/api/sandbox", ADMIN, Map.of("name", "Sandbox test", "changesetId", changesetId)).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        post("/api/sandbox/" + sandboxId + "/participants", ADMIN, Map.of("userId", idOf(INVITED))).expectStatus().isNoContent();
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenChangesets() {
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) get("/api/changesets", ADMIN).expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var changeset : open) {
            post("/api/changesets/" + changeset.get("id") + "/discard", ADMIN, Map.of()).expectStatus().isOk();
        }
    }

    @Test
    void anAdmin_andAnInvitedUser_canEnterTheSandbox() {
        get("/api/sandbox/" + sandboxId, ADMIN).expectStatus().isOk().expectBody().jsonPath("$.changesetId").isEqualTo(changesetId);
        get("/api/sandbox/" + sandboxId, INVITED).expectStatus().isOk();
        get("/api/sandbox/" + sandboxId + "/schema", INVITED).expectStatus().isOk();
    }

    @Test
    void anUninvitedUser_cantTellTheSandboxExists() {
        get("/api/sandbox/" + sandboxId, UNINVITED).expectStatus().isNotFound();
        get("/api/sandbox/" + sandboxId + "/schema", UNINVITED).expectStatus().isNotFound();
    }

    @Test
    void aNonAdmin_seesOnlyTheSandboxesTheyreInvitedTo() {
        assertThat(listAs(INVITED)).extracting(s -> s.get("id")).containsExactly(sandboxId);
        assertThat(listAs(UNINVITED)).isEmpty();

        webTestClient.delete().uri("/api/sandbox/" + sandboxId + "/participants/" + idOf(INVITED))
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isNoContent();

        assertThat(listAs(INVITED)).isEmpty();
    }

    // Being invited into a sandbox is where a user works, not what they may do: the changeset stays the admins'.
    @Test
    void anInvitedNonAdmin_cantReachTheChangesetTheSandboxShows() {
        get("/api/changesets/" + changesetId, INVITED).expectStatus().isNotFound();
        get("/api/changesets/" + changesetId + "/admin/grants/targets", INVITED).expectStatus().isNotFound();
    }

    @Test
    @SuppressWarnings("unchecked")
    void participants_listTheInvitedUsers() {
        List<Map<String, Object>> participants = (List<Map<String, Object>>) (List<?>) get("/api/sandbox/" + sandboxId + "/participants", ADMIN)
                .expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();

        assertThat(participants).extracting(p -> p.get("id")).containsExactly(idOf(INVITED).toString());
    }

    @Test
    void admins_areNeverInvited() {
        post("/api/sandbox/" + sandboxId + "/participants", ADMIN, Map.of("userId", idOf(ADMIN))).expectStatus().isBadRequest();
    }

    @Test
    void nonAdmins_cantStartSandboxesOrInvite() {
        post("/api/sandbox", INVITED, Map.of("name", "Mine")).expectStatus().isForbidden();
        post("/api/sandbox/" + sandboxId + "/participants", INVITED, Map.of("userId", idOf(UNINVITED))).expectStatus().isForbidden();
    }

    // For now a sandbox with a changeset lasts as long as the changeset is open.
    @Test
    void aSandbox_endsWithItsChangeset() {
        post("/api/changesets/" + changesetId + "/discard", ADMIN, Map.of()).expectStatus().isOk();

        get("/api/sandbox/" + sandboxId, ADMIN).expectStatus().isNotFound();
        assertThat(listAs(ADMIN)).isEmpty();
    }

    // A sandbox needn't show a changeset; one that doesn't is open until it's closed, and closing one that does leaves
    // its changeset open.
    @Test
    @SuppressWarnings("unchecked")
    void aSandboxWithNoChangeset_showsLive_andIsClosedOnItsOwn() {
        String bare = (String) post("/api/sandbox", ADMIN, Map.of("name", "Bare")).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        get("/api/sandbox/" + bare + "/schema", ADMIN).expectStatus().isOk();

        post("/api/sandbox/" + bare + "/close", ADMIN, Map.of()).expectStatus().isOk();
        get("/api/sandbox/" + bare, ADMIN).expectStatus().isNotFound();

        post("/api/sandbox/" + sandboxId + "/close", ADMIN, Map.of()).expectStatus().isOk();
        get("/api/changesets/" + changesetId, ADMIN).expectStatus().isOk();
        post("/api/sandbox/" + sandboxId + "/close", INVITED, Map.of()).expectStatus().isForbidden();
    }

    @Test
    void aClosedOrMadeUpSandbox_isNotFound() {
        get("/api/sandbox/" + UUID.randomUUID(), ADMIN).expectStatus().isNotFound();
        get("/api/sandbox/not-a-sandbox", ADMIN).expectStatus().isNotFound();
    }

    private WebTestClient.ResponseSpec get(String uri, String as) {
        return webTestClient.get().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(as)).exchange();
    }

    private WebTestClient.ResponseSpec post(String uri, String as, Object body) {
        return webTestClient.post().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(as)).bodyValue(body).exchange();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> listAs(String email) {
        return (List<Map<String, Object>>) (List<?>) get("/api/sandbox", email).expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
    }

    private UUID idOf(String email) {
        return userStore.findUserByEmail(email).orElseThrow().id();
    }
}
