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

    /**
     * A sandbox.
     *
     * @param id the sandbox
     * @return the sandbox, or empty
     */
    Optional<SandboxRecord> find(UUID id);

    /**
     * Every open sandbox.
     *
     * @return the sandboxes
     */
    List<SandboxRecord> listOpen();

    /**
     * The open sandboxes the user is invited to.
     *
     * @param userId the user
     * @return the sandboxes
     */
    List<SandboxRecord> listOpenFor(UUID userId);

    /**
     * A sandbox's participants.
     *
     * @param sandboxId the sandbox
     * @return the participants
     */
    List<SandboxParticipantRecord> participants(UUID sandboxId);

    /**
     * Whether a user is invited into a sandbox.
     *
     * @param sandboxId the sandbox
     * @param userId the user
     * @return whether they are
     */
    boolean isParticipant(UUID sandboxId, UUID userId);

    /**
     * The open sandbox showing this changeset, if any: at most one.
     *
     * @param changesetId the changeset
     * @return the sandbox, or empty
     */
    Optional<SandboxRecord> findOpenShowing(UUID changesetId);
}
