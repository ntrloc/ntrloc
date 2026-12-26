/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.task;

import org.ntrloc.graph.process.FlowableRefusals;
import org.ntrloc.graph.process.ProcessGroupStore;
import org.flowable.common.engine.api.FlowableException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tasks are every user's own work -- each sees and works the tasks assigned to them, or that they or a process group
 * they're in may claim -- so they live outside /api/admin, which is for admins only (SecurityConfig). The list of
 * process groups is the process editor's, so it stays there.
 */
@RestController
// java.util.Date is unavoidable here: TaskView.createTime mirrors Flowable's own Task.getCreateTime(), which predates
// java.time.
@SuppressWarnings("java:S2143")
public class TaskAdminController {

    /**
     * A task, as the UIs show it.
     *
     * @param id the task's id
     * @param name the task's name
     * @param processInstanceId the process instance it belongs to
     * @param assignee who it's assigned to, or null if unclaimed
     * @param createTime when it was created
     */
    public record TaskView(String id, String name, String processInstanceId, AssigneeView assignee, Date createTime) {}

    /**
     * id is Flowable's stored assignee (a security_user.id string); displayName/email are null if it no longer resolves
     * to a user.
     *
     * @param id the stored assignee
     * @param displayName the user's display name
     * @param email the user's email
     */
    public record AssigneeView(String id, String displayName, String email) {}

    /**
     * A process group, for the process editor.
     *
     * @param name the group's name
     */
    public record ProcessGroupView(String name) {}

    private final TaskService taskService;
    private final ProcessGroupStore groupStore;
    private final ExternalPrincipalResolver principalResolver;
    private final TaskViewAssembler taskViews;

    /**
     * Creates the controller.
     *
     * @param taskService lists, claims and completes tasks
     * @param groupStore the process groups
     * @param principalResolver who is asking
     * @param taskViews turns tasks into views
     */
    public TaskAdminController(TaskService taskService, ProcessGroupStore groupStore,
            ExternalPrincipalResolver principalResolver, TaskViewAssembler taskViews) {
        this.taskService = taskService;
        this.groupStore = groupStore;
        this.principalResolver = principalResolver;
        this.taskViews = taskViews;
    }

    // Admins see every task (useful with only a couple of seed accounts to test with);
    // everyone else sees only tasks assigned to them or where they're a candidate (by user id
    // directly, or via a process_group they belong to -- see ProcessGroupStore, deliberately
    // not Flowable's own unwired IdentityService).
    @GetMapping("/api/process/tasks")
    List<TaskView> listTasks(Authentication authentication) {
        NtrlocPrincipal principal = principalResolver.resolve(authentication);
        var query = taskService.createTaskQuery();
        if (!principal.isAdmin()) {
            Set<String> groupNames = groupStore.getGroupNamesForUser(principal.id());
            var or = query.or()
                    .taskAssignee(principal.id().toString())
                    .taskCandidateUser(principal.id().toString());
            if (!groupNames.isEmpty()) {
                or = or.taskCandidateGroupIn(List.copyOf(groupNames));
            }
            or.endOr();
        }
        return taskViews.toViews(query.list());
    }

    @PostMapping("/api/process/tasks/{id}/claim")
    ResponseEntity<?> claim(@PathVariable String id, Authentication authentication) {
        NtrlocPrincipal principal = principalResolver.resolve(authentication);
        try {
            taskService.claim(id, principal.id().toString());
            return ResponseEntity.ok(taskViews.toView(taskService.createTaskQuery().taskId(id).singleResult()));
        } catch (FlowableException e) {
            throw FlowableRefusals.refusal(e, "No such task.", "The task couldn't be claimed.");
        }
    }

    @PostMapping("/api/process/tasks/{id}/complete")
    ResponseEntity<?> complete(@PathVariable String id, @RequestBody(required = false) Map<String, Object> variables) {
        try {
            taskService.complete(id, variables == null ? Map.of() : variables);
            return ResponseEntity.noContent().build();
        } catch (FlowableException e) {
            throw FlowableRefusals.refusal(e, "No such task.", "The task couldn't be completed.");
        }
    }

    @GetMapping("/api/admin/process/groups")
    List<ProcessGroupView> listGroups() {
        return groupStore.listGroups().stream()
                .map(g -> new ProcessGroupView(g.name()))
                .toList();
    }
}
