/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.startup;

import org.flowable.dmn.api.DmnRepositoryService;
import org.flowable.engine.RepositoryService;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateStateMachineMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateStateMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTransitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateMachineView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Seeds a domain, through the same public APIs as any other caller; nothing else knows a domain is being initialized.
 * Implement what's needed in a component that also implements ApplicationRunner (not @PostConstruct, which runs before
 * event listeners are wired), calling initSchema, initData and initProcesses from run(), in that order.
 */
public interface DomainInitializer {

    /**
     * Implementations create item types, traits, links, properties, and controlled lists via
     * schemaService.applyMutations(...) -- the same API the admin UI's schema editor uses.
     *
     * @param schemaService applies the schema changes
     */
    default void initSchema(SchemaService schemaService) {
    }

    /**
     * Implementations seed domain data via jdbcClient and may store binary content.
     *
     * @param jdbcClient runs the SQL
     * @param binaryWrite stores binary content
     */
    default void initData(JdbcClient jdbcClient, BinaryWriteService binaryWrite) {
    }

    /**
     * Implementations deploy domain-specific BPMN processes and/or DMN decision tables, e.g. via
     * deployProcesses/deployDecisions below.
     *
     * @param repositoryService deploys BPMN processes
     * @param dmnRepositoryService deploys DMN decisions
     */
    default void initProcesses(RepositoryService repositoryService, DmnRepositoryService dmnRepositoryService) {
    }

    /**
     * Deploys BPMN processes from the classpath.
     *
     * @param repositoryService deploys them
     * @param deploymentName the deployment's name
     * @param classpathResources the processes' resource paths
     */
    default void deployProcesses(RepositoryService repositoryService, String deploymentName, String... classpathResources) {
        var builder = repositoryService.createDeployment().name(deploymentName);
        for (String resource : classpathResources) {
            builder.addClasspathResource(resource);
        }
        builder.deploy();
    }

    /**
     * Deploys DMN decisions from the classpath.
     *
     * @param dmnRepositoryService deploys them
     * @param deploymentName the deployment's name
     * @param classpathResources the decisions' resource paths
     */
    default void deployDecisions(DmnRepositoryService dmnRepositoryService, String deploymentName, String... classpathResources) {
        var builder = dmnRepositoryService.createDeployment().name(deploymentName);
        for (String resource : classpathResources) {
            builder.addClasspathResource(resource);
        }
        builder.deploy();
    }

    /**
     * Creates a full, named state machine for an existing item type in one call: the machine
     * itself, then every state, then every transition, resolving each transition's from/to state
     * by name against what the states batch just persisted. Three applyMutations batches are
     * unavoidable -- the machine id doesn't exist until CreateStateMachineMutation runs (states
     * need it), and state ids don't exist until CreateStateMutation runs (transitions need real
     * ids, not names). See StateDefinition/TransitionDefinition below.
     *
     * @param schemaService applies the schema changes
     * @param itemDefinitionId the item type
     * @param machineName the state machine's name
     * @param states its states
     * @param transitions its transitions
     */
    default void initStateMachine(SchemaService schemaService, UUID itemDefinitionId, String machineName,
                                   List<StateDefinition> states, List<TransitionDefinition> transitions) {
        schemaService.applyMutations(List.of(new CreateStateMachineMutation(itemDefinitionId, machineName, null)));

        UUID stateMachineId = schemaService.getAdminSchema().items().stream()
                .filter(item -> item.id().equals(itemDefinitionId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No item type with id: " + itemDefinitionId))
                .stateMachines().stream()
                .filter(m -> m.name().equals(machineName))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("State machine '" + machineName + "' was not created"))
                .id();

        schemaService.applyMutations(states.stream()
                .<DefinitionMutation>map(s -> new CreateStateMutation(
                        stateMachineId, s.name(), s.description(), s.entryProcessId(), s.exitProcessId()))
                .toList());

        List<AdminStateView> createdStates = schemaService.getAdminSchema().items().stream()
                .filter(item -> item.id().equals(itemDefinitionId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No item type with id: " + itemDefinitionId))
                .stateMachines().stream()
                .filter(m -> m.id().equals(stateMachineId))
                .findFirst()
                .map(AdminStateMachineView::states)
                .orElse(null);
        Map<String, UUID> resolved = Optional.ofNullable(createdStates)
                .map(List::stream)
                .orElseGet(Stream::empty)
                .collect(Collectors.toMap(AdminStateView::name, AdminStateView::id));

        schemaService.applyMutations(transitions.stream()
                .<DefinitionMutation>map(t -> new CreateTransitionMutation(
                        requireStateId(resolved, t.fromStateName()),
                        requireStateId(resolved, t.toStateName()),
                        t.name(), t.description(), t.processId(), t.guardCondition()))
                .toList());
    }

    private static UUID requireStateId(Map<String, UUID> stateIdsByName, String name) {
        UUID id = stateIdsByName.get(name);
        if (id == null) {
            throw new IllegalArgumentException(
                    "No state named '" + name + "' -- check it's included in the states passed to initStateMachine");
        }
        return id;
    }

    /**
     * A state to create via initStateMachine -- always a NORMAL state (the START/END pseudostates
     * come with the machine). Mirrors CreateStateMutation's fields, minus itemDefinitionId
     * (initStateMachine already takes that once for the whole batch).
     *
     * @param name the state's name
     * @param description what the state means
     * @param entryProcessId a process run on entering it
     * @param exitProcessId a process run on leaving it
     */
    record StateDefinition(String name, @Nullable String description,
                            @Nullable String entryProcessId, @Nullable String exitProcessId) {
        /**
         * A state with only a name.
         *
         * @param name the state's name
         */
        public StateDefinition(String name) {
            this(name, null, null, null);
        }
    }

    /** The name that stands for the START pseudostate in a TransitionDefinition. */
    String START_STATE = "__start__";
    /** The name that stands for the END pseudostate in a TransitionDefinition. */
    String END_STATE = "__end__";

    /**
     * A transition to create via initStateMachine. fromStateName/toStateName are plain names, not
     * ids -- see initStateMachine's own comment on why the ids can't exist yet when this record is
     * built. Use START_STATE / END_STATE to wire to the pseudostates.
     *
     * @param fromStateName the state it leaves, by name
     * @param toStateName the state it enters, by name
     * @param name the transition's name
     * @param description what it means
     * @param processId a process run on taking it
     * @param guardCondition a condition that must hold to take it
     */
    record TransitionDefinition(String fromStateName, String toStateName, String name,
                                 @Nullable String description, @Nullable String processId,
                                 @Nullable JsonNode guardCondition) {
        /**
         * A transition with only its states and name.
         *
         * @param fromStateName the state it leaves, by name
         * @param toStateName the state it enters, by name
         * @param name the transition's name
         */
        public TransitionDefinition(String fromStateName, String toStateName, String name) {
            this(fromStateName, toStateName, name, null, null, null);
        }
    }
}
