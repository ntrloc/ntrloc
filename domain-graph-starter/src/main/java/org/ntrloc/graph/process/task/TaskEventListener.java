/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.task;

import org.flowable.common.engine.api.delegate.event.AbstractFlowableEventListener;
import org.flowable.common.engine.api.delegate.event.FlowableEngineEventType;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEventType;
import org.ntrloc.graph.runtime.event.ClusterEventBroadcaster;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.EnumSet;

/**
 * Registered on SpringProcessEngineConfiguration (see ProcessEngineConfig) for these three event types. getTypes scopes
 * the listener; onEvent double-checks the type as a backstop.
 */
@Component
public class TaskEventListener extends AbstractFlowableEventListener {

    private static final Collection<FlowableEngineEventType> TYPES = EnumSet.of(
            FlowableEngineEventType.TASK_CREATED,
            FlowableEngineEventType.TASK_ASSIGNED,
            FlowableEngineEventType.TASK_COMPLETED);

    private final ClusterEventBroadcaster clusterEventBroadcaster;

    /**
     * Creates the listener.
     *
     * @param clusterEventBroadcaster tells the cluster a task changed
     */
    public TaskEventListener(ClusterEventBroadcaster clusterEventBroadcaster) {
        this.clusterEventBroadcaster = clusterEventBroadcaster;
    }

    @Override
    public Collection<? extends FlowableEventType> getTypes() {
        return TYPES;
    }

    @Override
    public void onEvent(FlowableEvent event) {
        if (TYPES.contains(event.getType())) {
            clusterEventBroadcaster.publish("taskChanged", event.getType().toString());
        }
    }

    // A broadcast hiccup (e.g. no subscribers, buffer pressure) must never fail the actual task
    // operation that triggered it -- the whole point of a signal that clients merely react to by
    // re-fetching is that it's allowed to be best-effort.
    @Override
    public boolean isFailOnException() {
        return false;
    }
}
