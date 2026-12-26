/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import org.ntrloc.graph.process.task.TaskViewAssembler;
import org.flowable.bpmn.constants.BpmnXMLConstants;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.common.engine.api.delegate.event.AbstractFlowableEventListener;
import org.flowable.common.engine.api.delegate.event.FlowableEngineEventType;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEventType;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.delegate.event.FlowableProcessStartedEvent;
import org.flowable.engine.impl.persistence.entity.ExecutionEntity;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.EnumSet;

/**
 * Sets the "principal" variable for a process started without an HTTP caller (a timer, signal or message start) to the
 * process's declared run-as user. Runs on PROCESS_STARTED, after the caller's variables are applied, so a real caller
 * is never overridden; a process that declares no run-as user gets none.
 */
@Component
public class ProcessRunAsUserListener extends AbstractFlowableEventListener {

    private static final Collection<FlowableEngineEventType> TYPES = EnumSet.of(FlowableEngineEventType.PROCESS_STARTED);

    private final RepositoryService repositoryService;
    private final InternalPrincipalResolver principalResolver;

    /**
     * RepositoryService is @Lazy: this listener is wired into the engine configuration that builds it.
     *
     * @param repositoryService reads the process definitions
     * @param principalResolver resolves the user a process runs as
     */
    public ProcessRunAsUserListener(@Lazy RepositoryService repositoryService, InternalPrincipalResolver principalResolver) {
        this.repositoryService = repositoryService;
        this.principalResolver = principalResolver;
    }

    @Override
    public Collection<? extends FlowableEventType> getTypes() {
        return TYPES;
    }

    @Override
    public void onEvent(FlowableEvent event) {
        if (!(event instanceof FlowableProcessStartedEvent startedEvent)) {
            return;
        }
        // getVariables() is null (not just missing the key) for the very common case of a start
        // with no variables supplied at all -- runtimeService.startProcessInstanceByKey(key), no
        // map -- exactly what a timer/signal/message start does, and exactly the case this
        // listener exists for.
        if (startedEvent.getVariables() != null
                && startedEvent.getVariables().containsKey(InternalPrincipalResolver.PRINCIPAL_VARIABLE)) {
            return;
        }

        // Read off the entity, not FlowableProcessStartedEvent.getProcessDefinitionId() -- that
        // method belongs to FlowableEngineEvent, a sibling interface the concrete event object
        // also implements, but not one FlowableProcessStartedEvent's own declared type exposes.
        ExecutionEntity execution = (ExecutionEntity) startedEvent.getEntity();
        String processDefinitionId = execution.getProcessDefinitionId();

        BpmnModel bpmnModel = repositoryService.getBpmnModel(processDefinitionId);
        // runAsUser holds a security_user.id, never an email.
        String runAsUser = bpmnModel.getMainProcess()
                .getAttributeValue(BpmnXMLConstants.FLOWABLE_EXTENSIONS_NAMESPACE, "runAsUser");
        if (runAsUser == null || runAsUser.isBlank()) {
            return;
        }

        NtrlocPrincipal principal = TaskViewAssembler.parseUserId(runAsUser)
                .flatMap(principalResolver::byId)
                .orElseThrow(() -> new IllegalStateException(
                        "Process '" + processDefinitionId + "' declares runAsUser '"
                                + runAsUser + "', which does not resolve to a known user"));

        // Stored as a bare UUID string, not the resolved principal object -- see
        // InternalPrincipalResolver.byId's own comment: a long-running process instance should
        // re-resolve the declared user's *current* state on each read, not act on a snapshot of
        // whatever was true at start time.
        execution.setVariable(InternalPrincipalResolver.PRINCIPAL_VARIABLE, principal.id().toString());
    }

    // A misconfigured runAsUser (declared but unresolvable) should fail the process start loudly,
    // not silently leave it running with no principal -- unlike TaskEventListener's broadcast,
    // this isn't best-effort.
    @Override
    public boolean isFailOnException() {
        return true;
    }
}
