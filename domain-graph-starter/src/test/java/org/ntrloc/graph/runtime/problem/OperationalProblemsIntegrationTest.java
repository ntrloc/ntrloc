/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

// Operational problems (docs/ntrloc-operational-problems-design.md §2): every area's problems in one list, typed by
// kind with their own fields and a general view, and actions done by the area that has the problem.
class OperationalProblemsIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String URI = "/api/admin/operations/problems";
    private static final TestProblems.Machine PRESS = new TestProblems.Machine("press-1", "The press");
    private static final TestProblems.Machine LATHE = new TestProblems.Machine("lathe-2", "The lathe");

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private TestProblems testProblems;

    @AfterEach
    void noProblems() {
        testProblems.clear();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> problems() {
        return webTestClient.get().uri(URI).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody().stream()
                .map(m -> (Map<String, Object>) m).toList();
    }

    private WebTestClient.ResponseSpec act(String key, String action, String as) {
        return webTestClient.post().uri(URI + "/{key}/actions/{action}", key, action).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(as)).exchange();
    }

    @Test
    void withNoProblems_theListIsEmpty() {
        assertThat(problems()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void aProblem_isSentWithItsKind_itsOwnFields_itsActions_andAGeneralView() {
        Instant since = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        testProblems.report(new TestProblems.Stopped(PRESS, "Out of paper", since));

        Map<String, Object> problem = problems().getFirst();
        assertThat(problem).containsEntry("key", "test.stopped:press-1").containsEntry("area", "test")
                .containsEntry("areaLabel", "Test machines").containsEntry("kind", "test.stopped");
        assertThat(Instant.parse((String) problem.get("since"))).isEqualTo(since);
        assertThat((Map<String, Object>) problem.get("fields")).containsEntry("reason", "Out of paper")
                .containsEntry("machine", Map.of("id", "press-1", "name", "The press"));
        assertThat((List<Map<String, Object>>) problem.get("actions"))
                .containsExactly(Map.of("id", "restart", "label", "Restart", "explanation", "Starts The press again."));
        Map<String, Object> view = (Map<String, Object>) problem.get("view");
        assertThat(view).containsEntry("summary", "The press has stopped").containsEntry("detail", "Out of paper")
                .containsEntry("link", Map.of("label", "The press", "path", "/machines/press-1"));
    }

    @Test
    void problems_comeNewestFirst() {
        Instant now = Instant.now();
        testProblems.report(new TestProblems.Unreachable(LATHE, now.minus(2, ChronoUnit.HOURS)));
        testProblems.report(new TestProblems.Stopped(PRESS, "Jammed", now.minus(5, ChronoUnit.MINUTES)));

        assertThat(problems()).extracting(p -> p.get("key")).containsExactly("test.stopped:press-1", "test.unreachable:lathe-2");
    }

    @Test
    void anAction_isDoneByItsArea_asTheAdmin_andWhatItResolvesIsGone() {
        testProblems.report(new TestProblems.Stopped(PRESS, "Jammed", Instant.now()));

        act("test.stopped:press-1", "restart", ADMIN).expectStatus().isNoContent();

        assertThat(testProblems.acted()).singleElement().satisfies(a -> {
            assertThat(a.key()).isEqualTo("test.stopped:press-1");
            assertThat(a.actionId()).isEqualTo("restart");
        });
        assertThat(problems()).isEmpty();
    }

    @Test
    void anActionOnAProblemSinceResolved_orThatItDoesntHave_isRefusedAsChanged() {
        act("test.stopped:press-1", "restart", ADMIN).expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.message").isEqualTo("This problem has been resolved meanwhile");

        testProblems.report(new TestProblems.Unreachable(LATHE, Instant.now()));
        act("test.unreachable:lathe-2", "restart", ADMIN).expectStatus().isEqualTo(409);
        assertThat(testProblems.acted()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void anAreaThatFailsToSay_isAProblemItself() {
        testProblems.failWith(new IllegalStateException("database unavailable"));

        Map<String, Object> problem = problems().getFirst();
        assertThat(problem).containsEntry("kind", "operations.areaFailed").containsEntry("key", "operations.areaFailed:test");
        assertThat((Map<String, Object>) problem.get("view")).containsEntry("summary", "Couldn't check Test machines for problems")
                .containsEntry("detail", "database unavailable");
    }

    @Test
    void onlyAdmins() {
        testProblems.report(new TestProblems.Stopped(PRESS, "Jammed", Instant.now()));
        webTestClient.get().uri(URI).header(HttpHeaders.AUTHORIZATION, bearerTokenFor("alice@example.com")).exchange().expectStatus().isForbidden();
        act("test.stopped:press-1", "restart", "alice@example.com").expectStatus().isForbidden();
        assertThat(testProblems.acted()).isEmpty();
    }
}
