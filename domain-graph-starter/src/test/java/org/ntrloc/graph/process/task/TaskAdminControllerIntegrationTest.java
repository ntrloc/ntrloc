/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.task;

import org.ntrloc.graph.process.ProcessGroupStore;
import org.junit.jupiter.api.BeforeEach;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TaskAdminController's task listing, claiming and completing, and process groups, on helloWorld's review task. Each
 * non-admin is a new user, as this needs "reviewers" process-group membership.
 */
class TaskAdminControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    // Every endpoint requires an authenticated caller. root is AuthorizationTestDataInitializer's
    // seeded admin; a request that sets its own Authorization header still uses that one.
    @BeforeEach
    void authenticateAsRoot() {
        webTestClient = webTestClient.mutate().defaultHeader(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).build();
    }

    @Autowired
    private RuntimeService runtimeService;

    @Autowired
    private TaskService taskService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private ProcessGroupStore groupStore;

    /**
     * Starts helloWorld and finds its review task, filtered in memory: the task query doesn't filter by process
     * instance.
     */
    private Task startProcessAndGetReviewTask() {
        ProcessInstance instance = runtimeService.startProcessInstanceByKey("helloWorld");
        return taskService.createTaskQuery()
                .taskCandidateGroup("reviewers")
                .list().stream()
                .filter(t -> t.getProcessInstanceId().equals(instance.getId()))
                .findFirst()
                .orElseThrow();
    }

    private UserStore.UserRecord createUser() {
        return userStore.createUser("Test User", "user-" + UUID.randomUUID() + "@example.com", false);
    }

    /**
     * Every test that starts an instance completes its task: a leftover "reviewers" task breaks other tests'
     * single-result queries.
     */
    private void completeTask(String taskId) {
        taskService.complete(taskId);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> listTasksAs(String email) {
        return (List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/process/tasks")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(Map.class)
                .returnResult()
                .getResponseBody();
    }

    // --- Listing, with per-principal filtering ---

    @Test
    void listTasks_asAdmin_showsEveryTask() {
        Task task = startProcessAndGetReviewTask();

        List<Map<String, Object>> tasks = listTasksAs("root@example.com");

        assertThat(tasks).extracting(t -> t.get("id")).contains(task.getId());
        completeTask(task.getId());
    }

    @Test
    void listTasks_forAUserWithNoAssignmentOrCandidacy_doesNotShowIt() {
        Task task = startProcessAndGetReviewTask();
        var unrelatedUser = createUser();

        List<Map<String, Object>> tasks = listTasksAs(unrelatedUser.email());

        assertThat(tasks).extracting(t -> t.get("id")).doesNotContain(task.getId());
        completeTask(task.getId());
    }

    @Test
    void listTasks_forTheAssignedUser_showsIt() {
        Task task = startProcessAndGetReviewTask();
        var assignee = createUser();
        taskService.claim(task.getId(), assignee.id().toString());

        List<Map<String, Object>> tasks = listTasksAs(assignee.email());

        assertThat(tasks).extracting(t -> t.get("id")).contains(task.getId());
        completeTask(task.getId());
    }

    // The assignee is stored as the user's id, so changing their email leaves the task theirs.
    @Test
    void listTasks_afterTheAssigneesEmailChanges_stillShowsItWithTheNewEmail() {
        Task task = startProcessAndGetReviewTask();
        var assignee = createUser();
        taskService.claim(task.getId(), assignee.id().toString());
        String newEmail = "renamed-" + UUID.randomUUID() + "@example.com";
        userStore.updateUser(assignee.id(), assignee.displayName(), newEmail, false);

        List<Map<String, Object>> tasks = listTasksAs(newEmail);

        assertThat(tasks).filteredOn(t -> task.getId().equals(t.get("id")))
                .singleElement()
                .extracting(t -> ((Map<?, ?>) t.get("assignee")).get("email"))
                .isEqualTo(newEmail);
        completeTask(task.getId());
    }

    @Test
    void listTasks_forAReviewersGroupMember_showsItViaCandidateGroup() {
        Task task = startProcessAndGetReviewTask();
        var reviewersGroup = groupStore.listGroups().stream()
                .filter(g -> g.name().equals("reviewers"))
                .findFirst()
                .orElseGet(() -> groupStore.createGroup("reviewers"));
        var candidate = createUser();
        groupStore.addUserToGroup(candidate.id(), reviewersGroup.id());

        List<Map<String, Object>> tasks = listTasksAs(candidate.email());

        assertThat(tasks).extracting(t -> t.get("id")).contains(task.getId());
        completeTask(task.getId());
    }

    // --- Claim ---

    @Test
    void claim_asAdmin_setsTheAssigneeToTheirUserId() {
        Task task = startProcessAndGetReviewTask();
        var root = userStore.findUserByEmail("root@example.com").orElseThrow();

        webTestClient.post().uri("/api/process/tasks/{id}/claim", task.getId())
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.assignee.id").isEqualTo(root.id().toString())
                .jsonPath("$.assignee.email").isEqualTo("root@example.com")
                .jsonPath("$.id").isEqualTo(task.getId());
        completeTask(task.getId());
    }

    @Test
    void claim_forAnUnknownTaskId_isNotFound() {
        webTestClient.post().uri("/api/process/tasks/{id}/claim", "no-such-task")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.message").isEqualTo("No such task.");
    }

    // --- Complete ---

    @Test
    void complete_advancesTheProcessPastTheTask() {
        Task task = startProcessAndGetReviewTask();
        taskService.claim(task.getId(), "root");

        webTestClient.post().uri("/api/process/tasks/{id}/complete", task.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of())
                .exchange()
                .expectStatus().isNoContent();

        assertThat(taskService.createTaskQuery().taskId(task.getId()).singleResult()).isNull();
    }

    @Test
    void complete_withNoRequestBody_isAcceptedAsNoVariables() {
        Task task = startProcessAndGetReviewTask();
        taskService.claim(task.getId(), "root");

        webTestClient.post().uri("/api/process/tasks/{id}/complete", task.getId())
                .exchange()
                .expectStatus().isNoContent();
    }

    @Test
    void complete_forAnUnknownTaskId_isNotFound() {
        webTestClient.post().uri("/api/process/tasks/{id}/complete", "no-such-task")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of())
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.message").isEqualTo("No such task.");
    }

    // --- Process groups ---

    @Test
    void listGroups_includesCreatedGroups() {
        String name = "group-" + UUID.randomUUID();
        groupStore.createGroup(name);

        webTestClient.get().uri("/api/admin/process/groups")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[?(@.name == '" + name + "')]").exists();
    }
}
