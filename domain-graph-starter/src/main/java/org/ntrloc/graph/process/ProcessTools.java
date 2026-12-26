/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import org.ntrloc.graph.runtime.mcp.McpPrincipalResolverAdapter;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.ntrloc.graph.process.task.TaskAdminController;
import org.ntrloc.graph.process.task.TaskViewAssembler;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The process tools offered over MCP. Every method needs a resolvable principal, but applies no permissions yet:
 * listTasks returns every task, and claimTask and completeTask take the user as a parameter.
 */
@Component
public class ProcessTools {

    private static final Logger LOG = LoggerFactory.getLogger(ProcessTools.class);

    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final TaskService taskService;
    private final McpPrincipalResolverAdapter principalResolver;
    private final TaskViewAssembler taskViews;
    private final UserStore userStore;

    /**
     * Creates the tools.
     *
     * @param repositoryService lists process definitions
     * @param runtimeService starts process instances
     * @param taskService lists, claims and completes tasks
     * @param principalResolver who is calling
     * @param taskViews turns tasks into views
     * @param userStore checks a claiming user exists
     */
    public ProcessTools(RepositoryService repositoryService, RuntimeService runtimeService, TaskService taskService,
                           McpPrincipalResolverAdapter principalResolver, TaskViewAssembler taskViews,
                           UserStore userStore) {
        this.repositoryService = repositoryService;
        this.runtimeService = runtimeService;
        this.taskService = taskService;
        this.principalResolver = principalResolver;
        this.taskViews = taskViews;
        this.userStore = userStore;
    }

    /**
     * Lists the deployed process definitions.
     *
     * @param requestContext the MCP request
     * @return the definitions
     */
    @McpTool(description = """
            Lists deployed BPMN process definitions: id, key, name, version, and deployment id.

            The id (not the key) is what runProcess needs -- Flowable's own id format encodes key,
            version, and a generated suffix (e.g. "helloWorld:1:1"), and multiple versions of the
            same key can be deployed at once.
            """)
    public List<ProcessAdminController.ProcessDefinitionView> listProcesses(McpSyncRequestContext requestContext) {
        principalResolver.requirePrincipal(requestContext);
        try {
            LOG.info("Listing process definitions");
            return repositoryService.createProcessDefinitionQuery().list().stream()
                    .map(ProcessTools::toDefinitionView)
                    .toList();
        } catch (Exception e) {
            LOG.error("Error while listing process definitions", e);
            throw failure("Couldn't list the processes.", e);
        }
    }

    /**
     * Starts an instance of a deployed process definition.
     *
     * @param definitionId the definition's id
     * @param requestContext the MCP request
     * @return the instance, and whether it already ended
     */
    @McpTool(description = """
            Starts a new instance of a deployed process definition, returning its instance id and
            whether it already ran to completion synchronously (ended=true) or is now paused at a
            User Task (ended=false, see listTasks).
            """)
    public ProcessAdminController.ProcessInstanceView runProcess(@McpToolParam(description = """
            The process definition id, exactly as returned by listProcesses (not just the key).
            """) String definitionId, McpSyncRequestContext requestContext) {
        principalResolver.requirePrincipal(requestContext);
        try {
            LOG.info("Starting process instance for definition {}", definitionId);
            ProcessInstance instance = runtimeService.startProcessInstanceById(definitionId);
            return new ProcessAdminController.ProcessInstanceView(instance.getId(), instance.isEnded());
        } catch (Exception e) {
            LOG.error("Error while starting process instance", e);
            throw failure("Couldn't start the process.", e);
        }
    }

    /**
     * Lists the tasks awaiting action.
     *
     * @param requestContext the MCP request
     * @return the tasks
     */
    @McpTool(description = """
            Lists every runtime User Task currently awaiting action, across all process instances:
            id, name, process instance id, current assignee (null if unclaimed), and created time.
            """)
    public List<TaskAdminController.TaskView> listTasks(McpSyncRequestContext requestContext) {
        principalResolver.requirePrincipal(requestContext);
        try {
            LOG.info("Listing tasks");
            return taskViews.toViews(taskService.createTaskQuery().list());
        } catch (Exception e) {
            LOG.error("Error while listing tasks", e);
            throw failure("Couldn't list the tasks.", e);
        }
    }

    /**
     * Claims a task for a user.
     *
     * @param taskId the task
     * @param assignee the claiming user's id
     * @param requestContext the MCP request
     * @return the task, now assigned
     */
    @McpTool(description = """
            Claims a task for a specific user, making them its assignee so they (and only they)
            can complete it. Returns the task's updated state.
            """)
    public TaskAdminController.TaskView claimTask(
            @McpToolParam(description = "The task id, exactly as returned by listTasks.") String taskId,
            @McpToolParam(description = "The id (a UUID) of the user claiming the task.") String assignee,
            McpSyncRequestContext requestContext) {
        principalResolver.requirePrincipal(requestContext);
        try {
            LOG.info("Claiming task {} for {}", taskId, assignee);
            UUID userId = UUID.fromString(assignee.trim());
            if (userStore.findUserById(userId).isEmpty()) {
                throw new IllegalArgumentException("No user with id " + userId);
            }
            taskService.claim(taskId, userId.toString());
            return taskViews.toView(taskService.createTaskQuery().taskId(taskId).singleResult());
        } catch (Exception e) {
            LOG.error("Error while claiming task", e);
            throw failure("Couldn't claim the task.", e);
        }
    }

    /**
     * Completes a task.
     *
     * @param taskId the task
     * @param variables variables to set on the process instance; may be null
     * @param requestContext the MCP request
     * @return a confirmation
     */
    @McpTool(description = """
            Completes a task, advancing its process instance past it (which may immediately reach
            the end of the process, or pause again at a further User Task). Optional variables are
            set on the process instance as part of completing.
            """)
    public String completeTask(
            @McpToolParam(description = "The task id, exactly as returned by listTasks.") String taskId,
            @McpToolParam(description = "Optional process variables to set on completion.", required = false) Map<String, Object> variables,
            McpSyncRequestContext requestContext) {
        principalResolver.requirePrincipal(requestContext);
        try {
            LOG.info("Completing task {}", taskId);
            taskService.complete(taskId, variables == null ? Map.of() : variables);
            return "Task " + taskId + " completed.";
        } catch (Exception e) {
            LOG.error("Error while completing task", e);
            throw failure("Couldn't complete the task.", e);
        }
    }

    /**
     * What the tool's caller is told: the app's own words, never the engine's or a library's; the cause is already
     * logged, with the request's trace id.
     */
    private static RuntimeException failure(String otherwise, Exception e) {
        String reason = switch (e) {
            case org.flowable.common.engine.api.FlowableObjectNotFoundException _ -> "No such process or task.";
            case org.flowable.common.engine.api.FlowableTaskAlreadyClaimedException _ -> "Someone else has already claimed this task.";
            case IllegalArgumentException a when org.ntrloc.graph.runtime.error.ErrorResponses.thrownByThisApp(a) -> a.getMessage();
            default -> otherwise;
        };
        io.opentelemetry.api.trace.SpanContext span = io.opentelemetry.api.trace.Span.current().getSpanContext();
        return new RuntimeException(span.isValid() ? reason + " (trace " + span.getTraceId() + ")" : reason);
    }

    private static ProcessAdminController.ProcessDefinitionView toDefinitionView(ProcessDefinition definition) {
        return new ProcessAdminController.ProcessDefinitionView(
                definition.getId(), definition.getKey(), definition.getName(),
                definition.getVersion(), definition.getDeploymentId());
    }
}
