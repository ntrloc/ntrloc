package org.ntrloc.graph.draft;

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

// Applying and discarding a draft (docs/ntrloc-drafts-plan.md step 1.7). Grants aren't drafted any more
// (docs/ntrloc-roles-plan.md A.4); what a draft applies -- groups and memberships -- is covered by
// DraftGroupsIntegrationTest.
class DraftApplyIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String INVITED = "alice@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    private UUID draftId;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void startADraftWithAliceInvited() {
        discardOpenDrafts();
        draftId = UUID.fromString((String) webTestClient.post().uri("/api/drafts").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("name", "Draft apply test")).exchange().expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id"));
        UUID alice = userStore.findUserByEmail(INVITED).orElseThrow().id();
        webTestClient.post().uri("/api/drafts/" + draftId + "/participants").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("userId", alice)).exchange().expectStatus().isNoContent();
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenDrafts() {
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/drafts")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var draft : open) {
            webTestClient.post().uri("/api/drafts/" + draft.get("id") + "/discard").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                    .exchange().expectStatus().isOk();
        }
    }

    private WebTestClient.ResponseSpec post(String action, String as) {
        return webTestClient.post().uri("/api/drafts/" + draftId + "/" + action).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(as)).exchange();
    }

    @Test
    @SuppressWarnings("unchecked")
    void applying_closesTheDraft() {
        Map<String, Object> body = post("apply", ADMIN).expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();

        assertThat(((Map<String, Object>) body.get("draft")).get("status")).isEqualTo("APPLIED");
        post("apply", ADMIN).expectStatus().isNotFound();
    }

    @Test
    void onlyAnAdminCanApply() {
        post("apply", INVITED).expectStatus().isForbidden();
        post("apply", ADMIN).expectStatus().isOk();
    }

    @Test
    void aDiscardedDraft_cantBeAppliedOrDiscardedAgain() {
        post("discard", ADMIN).expectStatus().isOk();

        post("apply", ADMIN).expectStatus().isNotFound();
        post("discard", ADMIN).expectStatus().isNotFound();
    }
}
