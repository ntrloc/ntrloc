/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.task;

import org.flowable.task.api.Task;
import org.ntrloc.graph.process.task.TaskAdminController.AssigneeView;
import org.ntrloc.graph.process.task.TaskAdminController.TaskView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Builds TaskViews for both the admin REST API and the MCP process tools. A Flowable task's assignee is a
 * security_user.id string; it's resolved here to the user's current display name and email, in one batched lookup for
 * the whole list rather than one query per task.
 */
@Component
public class TaskViewAssembler {

    private final UserStore userStore;

    /**
     * Creates the assembler.
     *
     * @param userStore resolves assignees
     */
    public TaskViewAssembler(UserStore userStore) {
        this.userStore = userStore;
    }

    /**
     * A task's view.
     *
     * @param task the task
     * @return its view
     */
    public TaskView toView(Task task) {
        return toViews(List.of(task)).getFirst();
    }

    /**
     * Views of tasks, resolving their assignees in one lookup.
     *
     * @param tasks the tasks
     * @return their views, in the same order
     */
    public List<TaskView> toViews(List<Task> tasks) {
        Set<UUID> assigneeIds = new HashSet<>();
        tasks.forEach(task -> parseUserId(task.getAssignee()).ifPresent(assigneeIds::add));
        Map<UUID, UserStore.UserRecord> users = userStore.findUsersByIds(assigneeIds).stream()
                .collect(Collectors.toMap(UserStore.UserRecord::id, Function.identity()));
        return tasks.stream()
                .map(task -> new TaskView(task.getId(), task.getName(), task.getProcessInstanceId(),
                        toAssigneeView(task.getAssignee(), users), task.getCreateTime()))
                .toList();
    }

    private static AssigneeView toAssigneeView(String assignee, Map<UUID, UserStore.UserRecord> users) {
        if (assignee == null) {
            return null;
        }
        return parseUserId(assignee).map(users::get)
                .map(user -> new AssigneeView(assignee, user.displayName(), user.email()))
                .orElse(new AssigneeView(assignee, null, null));
    }

    /**
     * A stored assignee as a user id.
     *
     * @param value the stored assignee
     * @return the user id, or empty when there's none or it isn't a UUID
     */
    public static Optional<UUID> parseUserId(String value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value.trim()));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }
}
