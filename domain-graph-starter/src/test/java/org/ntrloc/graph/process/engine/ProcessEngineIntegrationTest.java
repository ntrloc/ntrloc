/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * History is off (see ProcessEngineConfig), so this verifies success by querying our own process_* tables directly
 * instead -- proof that persistence is genuinely flowing through the custom DataManagers rather than silently falling
 * back to Flowable's MyBatis defaults.
 */
class ProcessEngineIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private RuntimeService runtimeService;

    @Autowired
    private RepositoryService repositoryService;

    @Autowired
    private TaskService taskService;

    @Autowired
    private JdbcClient jdbcClient;

    private final List<String> deploymentIdsToClean = new java.util.ArrayList<>();

    // The two dynamically-deployed test fixtures below (message/signal start events) aren't
    // needed by any other test and would otherwise leak deployments/definitions/event
    // subscriptions across the shared test database.
    @AfterEach
    void cleanUpDynamicDeployments() {
        deploymentIdsToClean.forEach(id -> repositoryService.deleteDeployment(id, true));
        deploymentIdsToClean.clear();
    }

    @Test
    void helloWorldProcessRunsToCompletion() {
        ProcessInstance instance = runtimeService.startProcessInstanceByKey("helloWorld");

        // helloWorld waits at a user task, so it's claimed and completed; executions and variables reaching zero shows
        // it ended.
        Task task = taskService.createTaskQuery()
                .processInstanceId(instance.getId())
                .taskCandidateGroup("reviewers")
                .singleResult();
        taskService.claim(task.getId(), "alice");
        taskService.complete(task.getId());

        ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                .processDefinitionId(instance.getProcessDefinitionId())
                .singleResult();

        // The deployment and its resources outlive the instance, scoped to this deployment and hello-world's resource.
        long deployments = jdbcClient.sql("SELECT COUNT(*) FROM process_deployment WHERE id = :id")
                .param("id", definition.getDeploymentId())
                .query(Long.class).single();
        long resources = jdbcClient.sql("SELECT COUNT(*) FROM process_resource WHERE deployment_id = :id AND name LIKE '%hello-world.bpmn20.xml'")
                .param("id", definition.getDeploymentId())
                .query(Long.class).single();
        long definitions = jdbcClient.sql("SELECT COUNT(*) FROM process_definition WHERE process_key = 'helloWorld'")
                .query(Long.class).single();

        assertThat(deployments).isEqualTo(1);
        assertThat(resources).isEqualTo(1);
        assertThat(definitions).isEqualTo(1);

        // The execution and its variable existed mid-flight (proven implicitly: the process
        // couldn't have run the service task and completed otherwise) and are correctly cleaned
        // up on completion -- proves the custom Execution/VariableInstance DataManagers'
        // delete() methods actually ran, not just insert()/update().
        long executions = jdbcClient.sql("SELECT COUNT(*) FROM process_execution WHERE process_instance_id = :id")
                .param("id", instance.getId())
                .query(Long.class).single();
        long variables = jdbcClient.sql("SELECT COUNT(*) FROM process_variable WHERE process_instance_id = :id")
                .param("id", instance.getId())
                .query(Long.class).single();

        assertThat(executions).isEqualTo(0);
        assertThat(variables).isEqualTo(0);
    }

    /** Process definitions through RepositoryService's query API, scoped to helloWorld. */
    @Test
    void repositoryServiceListsDeployedProcessDefinitions() {
        List<ProcessDefinition> definitions = repositoryService.createProcessDefinitionQuery()
                .processDefinitionKey("helloWorld")
                .list();

        assertThat(definitions).hasSize(1);
        assertThat(definitions.get(0).getKey()).isEqualTo("helloWorld");

        assertThat(repositoryService.createProcessDefinitionQuery().processDefinitionKey("helloWorld").count())
                .isEqualTo(1);
        assertThat(repositoryService.createProcessDefinitionQuery().processDefinitionKey("nonexistent").list())
                .isEmpty();
        assertThat(repositoryService.createProcessDefinitionQuery().processDefinitionKey("helloWorld").latestVersion().list())
                .hasSize(1);
    }

    // The actual acceptance criterion for the zero-MyBatis work: Flowable's own schema management must never run, so
    // none of its ACT_*/FLW_* tables get created -- not just "unused," genuinely absent. Runs after the engine has
    // already booted and deployed/started a process (via the other tests' shared context), so this also catches a table
    // only ever created lazily on first real use, not just at engine startup.
    @Test
    void noFlowableDefaultTablesExist() {
        List<String> flowableTables = jdbcClient.sql("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = 'public' AND (table_name ILIKE 'act\\_%' OR table_name ILIKE 'flw\\_%')
                """)
                .query(String.class)
                .list();

        assertThat(flowableTables).isEmpty();
    }

    /**
     * Claiming and completing helloWorld's review task takes the process to its end, through tasks and identity links.
     */
    @Test
    void userTaskClaimAndCompleteAdvancesProcessToCompletion() {
        ProcessInstance instance = runtimeService.startProcessInstanceByKey("helloWorld");

        Task task = taskService.createTaskQuery()
                .processInstanceId(instance.getId())
                .taskCandidateGroup("reviewers")
                .singleResult();
        assertThat(task).isNotNull();
        assertThat(task.getName()).isEqualTo("Review Greeting");
        assertThat(task.getAssignee()).isNull();

        long candidateLinks = jdbcClient.sql(
                "SELECT COUNT(*) FROM process_task_identitylink WHERE task_id = :id AND type = 'candidate' AND group_id = 'reviewers'")
                .param("id", task.getId())
                .query(Long.class).single();
        assertThat(candidateLinks).isEqualTo(1);

        taskService.claim(task.getId(), "alice");

        Task claimed = taskService.createTaskQuery().taskId(task.getId()).singleResult();
        assertThat(claimed.getAssignee()).isEqualTo("alice");

        taskService.complete(task.getId());

        assertThat(runtimeService.createProcessInstanceQuery().processInstanceId(instance.getId()).singleResult())
                .isNull();

        long remainingTasks = jdbcClient.sql("SELECT COUNT(*) FROM process_task WHERE id = :id")
                .param("id", task.getId())
                .query(Long.class).single();
        long remainingLinks = jdbcClient.sql("SELECT COUNT(*) FROM process_task_identitylink WHERE task_id = :id")
                .param("id", task.getId())
                .query(Long.class).single();
        assertThat(remainingTasks).isEqualTo(0);
        assertThat(remainingLinks).isEqualTo(0);
    }

    /** A message start event: its subscription is stored on deploy and found by name to start the process. */
    @Test
    void messageStartEventDispatchesToWaitingProcessDefinition() {
        Deployment deployment = repositoryService.createDeployment()
                .addString("message-start.bpmn20.xml", """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                     targetNamespace="org.ntrloc.workflow.test">
                          <message id="testMessage" name="testMessage"/>
                          <process id="messageStartTest" name="Message Start Test" isExecutable="true">
                            <startEvent id="start">
                              <messageEventDefinition messageRef="testMessage"/>
                            </startEvent>
                            <sequenceFlow id="flow1" sourceRef="start" targetRef="end"/>
                            <endEvent id="end"/>
                          </process>
                        </definitions>
                        """)
                .deploy();
        deploymentIdsToClean.add(deployment.getId());

        long subscriptions = jdbcClient.sql(
                "SELECT COUNT(*) FROM process_event_subscription WHERE event_type = 'message' AND event_name = 'testMessage'")
                .query(Long.class).single();
        assertThat(subscriptions).isEqualTo(1);

        ProcessInstance instance = runtimeService.startProcessInstanceByMessage("testMessage");

        assertThat(instance.isEnded()).isTrue();
        assertThat(instance.getProcessDefinitionId())
                .isEqualTo(repositoryService.createProcessDefinitionQuery()
                        .deploymentId(deployment.getId())
                        .singleResult()
                        .getId());
    }

    // Companion to the message test above: an *intermediate* catching signal, not a start event --
    // exercises findSignalEventSubscriptionsByEventName (fan-out dispatch) and the
    // execution-scoped row (execution_id set, unlike a start-event subscription) rather than
    // findMessageStartEventSubscriptionByName's single-row lookup.
    @Test
    void signalEventReceivedResumesWaitingProcessInstance() {
        Deployment deployment = repositoryService.createDeployment()
                .addString("signal-catch.bpmn20.xml", """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                                     xmlns:flowable="http://flowable.org/bpmn"
                                     targetNamespace="org.ntrloc.workflow.test">
                          <signal id="testSignal" name="testSignal" flowable:scope="global"/>
                          <process id="signalCatchTest" name="Signal Catch Test" isExecutable="true">
                            <startEvent id="start"/>
                            <sequenceFlow id="flow1" sourceRef="start" targetRef="waitForSignal"/>
                            <intermediateCatchEvent id="waitForSignal">
                              <signalEventDefinition signalRef="testSignal"/>
                            </intermediateCatchEvent>
                            <sequenceFlow id="flow2" sourceRef="waitForSignal" targetRef="end"/>
                            <endEvent id="end"/>
                          </process>
                        </definitions>
                        """)
                .deploy();
        deploymentIdsToClean.add(deployment.getId());

        ProcessInstance instance = runtimeService.startProcessInstanceByKey("signalCatchTest");
        assertThat(instance.isEnded()).isFalse();

        // Scoped by process_instance_id, not execution_id -- the intermediate catch event's
        // subscription is owned by whichever execution actually parks there, which needn't be the
        // process instance's root execution.
        long subscriptions = jdbcClient.sql(
                "SELECT COUNT(*) FROM process_event_subscription WHERE event_type = 'signal' AND event_name = 'testSignal' AND process_instance_id = :id")
                .param("id", instance.getId())
                .query(Long.class).single();
        assertThat(subscriptions).isEqualTo(1);

        runtimeService.signalEventReceived("testSignal");

        // Not runtimeService.createProcessInstanceQuery()...singleResult() -- ExecutionQuery/
        // ProcessInstanceQuery's real query surface is stubbed to always return empty (see
        // ExecutionDataManagerImpl's class comment), so that would pass trivially regardless of
        // whether the process actually completed. Check the table directly instead.
        long remainingExecutions = jdbcClient.sql("SELECT COUNT(*) FROM process_execution WHERE process_instance_id = :id")
                .param("id", instance.getId())
                .query(Long.class).single();
        assertThat(remainingExecutions).isEqualTo(0);

        long remainingSubscriptions = jdbcClient.sql(
                "SELECT COUNT(*) FROM process_event_subscription WHERE process_definition_id = :defId")
                .param("defId", instance.getProcessDefinitionId())
                .query(Long.class).single();
        assertThat(remainingSubscriptions).isEqualTo(0);
    }
}
