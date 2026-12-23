/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reading the sandbox registry (tables sandbox, sandbox_participant). */
public interface SandboxStoreReader {

    Optional<SandboxRecord> find(UUID id);

    List<SandboxRecord> listOpen();

    /** The open sandboxes the user is invited to. */
    List<SandboxRecord> listOpenFor(UUID userId);

    List<SandboxParticipantRecord> participants(UUID sandboxId);

    boolean isParticipant(UUID sandboxId, UUID userId);

    /** The open sandbox showing this changeset, if any: at most one (docs/ntrloc-changesets-plan.md Phase 5). */
    Optional<SandboxRecord> findOpenShowing(UUID changesetId);
}
