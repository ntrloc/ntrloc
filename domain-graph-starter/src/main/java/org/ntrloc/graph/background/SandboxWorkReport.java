package org.ntrloc.graph.background;

import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Sandboxes' background work, for the Background work card (docs/ntrloc-changesets-plan.md step 5.7). */
public interface SandboxWorkReport {

    /** A sandbox with work in flight: each type it's working out, and the live edits it has yet to take in. */
    record SandboxWork(UUID sandboxId, String sandboxName, List<TypeWork> types, long itemsQueued, OffsetDateTime startedAt,
                       @Nullable OffsetDateTime progressedAt, long failures) {}

    /** One type: starting (its copy of live's categories not made yet), or a pass with what's done and left. */
    record TypeWork(UUID itemTypeId, String itemTypeName, boolean starting, long itemsDone, long itemsLeft) {}

    List<SandboxWork> sandboxWork();
}
