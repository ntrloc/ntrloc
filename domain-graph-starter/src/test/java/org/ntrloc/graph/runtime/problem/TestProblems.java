/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.problem;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.stereotype.Component;

// An area with problems in the shared test context, as peering or the DAM would be: none unless a test sets some up.
// Its kinds are typed, as a real area's are: a machine that has stopped, which can be restarted, and one that can't be
// reached, which can't be helped from here.
@Component
public class TestProblems implements OperationalProblems<TestProblems.TestProblem> {

    public sealed interface TestProblem extends OperationalProblem permits Stopped, Unreachable, Serviced, PeerHeld {
    }

    public record Machine(String id, String name) {
    }

    public record Stopped(Machine machine, String reason, Instant since) implements TestProblem {
        @Override
        public String key() {
            return OperationalProblem.key("test", kind(), machine.id());
        }

        @Override
        public String kind() {
            return "stopped";
        }

        @Override
        public List<ProblemAction> actions() {
            return List.of(new ProblemAction("restart", "Restart", "Starts " + machine.name() + " again."));
        }

        @Override
        public ProblemView view() {
            return new ProblemView(machine.name() + " has stopped", reason, new ProblemView.ProblemLink(machine.name(), "/machines/" + machine.id()));
        }
    }

    public record Unreachable(Machine machine, Instant since) implements TestProblem {
        @Override
        public String key() {
            return OperationalProblem.key("test", kind(), machine.id());
        }

        @Override
        public String kind() {
            return "unreachable";
        }

        @Override
        public ProblemView view() {
            return new ProblemView("Can't reach " + machine.name(), null);
        }
    }

    // A peer's, as peering's kinds are: the Peering screen points to them by the relationship (operational problems §3.9).
    public record Peer(String relationshipId, String name) {
    }

    public record PeerHeld(Peer peer, Instant since) implements TestProblem {
        @Override
        public String key() {
            return OperationalProblem.key("test", kind(), peer.relationshipId());
        }

        @Override
        public String kind() {
            return "peer-held";
        }

        @Override
        public ProblemView view() {
            return new ProblemView("Changes to " + peer.name() + " are held up", null);
        }
    }

    // Down for servicing, as planned: something to know, not something wrong.
    public record Serviced(Machine machine, Instant since) implements TestProblem {
        @Override
        public String key() {
            return OperationalProblem.key("test", kind(), machine.id());
        }

        @Override
        public String kind() {
            return "serviced";
        }

        @Override
        public Severity severity() {
            return Severity.NOTICE;
        }

        @Override
        public ProblemView view() {
            return new ProblemView(machine.name() + " is being serviced", null);
        }
    }

    public record Acted(String key, String actionId, String by) {
    }

    private final Map<String, TestProblem> problems = new ConcurrentHashMap<>();
    private final List<Acted> acted = new CopyOnWriteArrayList<>();
    private volatile RuntimeException failure;
    private final ProblemsChanged changed;

    public TestProblems(ProblemsChanged changed) {
        this.changed = changed;
    }

    public void report(TestProblem problem) {
        problems.put(problem.key(), problem);
        changed.publish();
    }

    /** Resolved without telling open screens: what an admin acting on a stale screen meets. */
    public void resolveQuietly(String key) {
        problems.remove(key);
    }

    public void failWith(RuntimeException e) {
        failure = e;
    }

    public List<Acted> acted() {
        return List.copyOf(acted);
    }

    public void clear() {
        problems.clear();
        acted.clear();
        failure = null;
        changed.publish();
    }

    @Override
    public String area() {
        return "test";
    }

    @Override
    public String label() {
        return "Test machines";
    }

    @Override
    public List<TestProblem> current() {
        if (failure != null) throw failure;
        return new ArrayList<>(problems.values());
    }

    // Restarting resolves it: the problem is gone.
    @Override
    public void act(TestProblem problem, String actionId, NtrlocPrincipal by) {
        acted.add(new Acted(problem.key(), actionId, by.id().toString()));
        problems.remove(problem.key());
        changed.publish();
    }
}
