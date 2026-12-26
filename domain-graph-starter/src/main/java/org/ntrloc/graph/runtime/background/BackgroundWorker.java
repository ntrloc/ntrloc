/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.background;

import org.ntrloc.graph.configuration.access.category.CategoryRecalculations;
import org.ntrloc.graph.runtime.event.ClusterEventBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Every node works background tasks, a batch at a time, until none has anything to do: always the first task in order
 * with work (live's own before sandboxes'). After each batch it tells admins, whose Background work card reads again.
 * On shutdown (SIGTERM) it takes no further batch; the one in flight commits or rolls back, and another node goes on
 * from the saved cursor.
 */
@Component
public class BackgroundWorker implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(BackgroundWorker.class);

    private final List<BackgroundTask> tasks;
    private final ClusterEventBroadcaster events;
    private volatile boolean running;

    /**
     * Creates the worker.
     *
     * @param tasks the background tasks, in their order
     * @param events tells admins when work moves
     */
    public BackgroundWorker(List<BackgroundTask> tasks, ClusterEventBroadcaster events) {
        this.tasks = List.copyOf(tasks);
        this.events = events;
    }

    @Scheduled(fixedDelayString = "${ntrloc.background.poll:PT2S}", initialDelayString = "${ntrloc.background.poll:PT2S}")
    void work() {
        try {
            while (running && workOneBatch()) {
                announce();
            }
        } catch (RuntimeException e) {
            LOG.warn("Background work failed; it's tried again shortly", e);
        }
    }

    private boolean workOneBatch() {
        for (BackgroundTask task : tasks) {
            if (task.workOneBatch()) return true;
        }
        return false;
    }

    private void announce() {
        try {
            events.publish(CategoryRecalculations.BACKGROUND_WORK_CHANGED, "");
        } catch (RuntimeException e) {
            LOG.warn("Couldn't tell browsers that background work changed", e);
        }
    }

    @Override
    public void start() {
        running = true;
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    // Stops before the web server and the database go.
    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }
}
