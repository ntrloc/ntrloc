/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Every area's problems, in one list, and the way to act on one: what the Operations screen reads. Asks the areas each
 * time; nothing is cached or stored.
 */
@Service
public class OperationalProblemsService {

    private static final Logger LOG = LoggerFactory.getLogger(OperationalProblemsService.class);

    /**
     * A problem and the area that reported it (whose id and label go with it to the screen).
     *
     * @param area the area's id
     * @param areaLabel the area as an admin knows it
     * @param problem the problem
     */
    public record Reported(String area, String areaLabel, OperationalProblem problem) {

        /**
         * Area and kind, as the screen knows a kind: "peering.messageRefused".
         *
         * @return the kind
         */
        public String kind() {
            return area + "." + problem.kind();
        }
    }

    /** The problem is gone, or no longer has that action: the screen showed something that has since changed. */
    public static class ProblemChangedException extends RuntimeException {
        ProblemChangedException(String message) {
            super(message);
        }
    }

    private final List<OperationalProblems<?>> areas;

    /**
     * Creates the service.
     *
     * @param areas every area that reports problems, in order
     */
    public OperationalProblemsService(ObjectProvider<OperationalProblems<?>> areas) {
        this.areas = areas.orderedStream().toList();
    }

    /**
     * Every area's problems now, newest first. An area that fails to say is reported as {@link AreaFailed}.
     *
     * @return the problems
     */
    public List<Reported> current() {
        List<Reported> all = new ArrayList<>();
        for (OperationalProblems<?> area : areas) {
            try {
                for (OperationalProblem problem : area.current()) all.add(new Reported(area.area(), area.label(), problem));
            } catch (RuntimeException e) {
                LOG.warn("Couldn't work out the problems of {}", area.area(), e);
                String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                all.add(new Reported(AreaFailed.OPERATIONS, "Operations", new AreaFailed(area.area(), area.label(), error, Instant.now())));
            }
        }
        all.sort(Comparator.comparing((Reported r) -> r.problem().since()).reversed());
        return all;
    }

    /**
     * Does an action on a problem, if the problem is still current and still has it.
     *
     * @param key the problem's key
     * @param actionId the action
     * @param by the admin who chose it
     */
    public void act(String key, String actionId, NtrlocPrincipal by) {
        for (OperationalProblems<?> area : areas) {
            if (actOn(area, key, actionId, by)) return;
        }
        throw new ProblemChangedException("This problem has been resolved meanwhile");
    }

    /** Typed per area, so the area gets its own kind back. */
    private static <P extends OperationalProblem> boolean actOn(OperationalProblems<P> area, String key, String actionId, NtrlocPrincipal by) {
        for (P problem : area.current()) {
            if (!problem.key().equals(key)) continue;
            if (problem.actions().stream().noneMatch(a -> a.id().equals(actionId))) {
                throw new ProblemChangedException("This problem has changed meanwhile: that can't be done now");
            }
            area.act(problem, actionId, by);
            return true;
        }
        return false;
    }
}
