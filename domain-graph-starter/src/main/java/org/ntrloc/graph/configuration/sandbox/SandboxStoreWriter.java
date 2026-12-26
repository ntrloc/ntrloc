/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.springframework.lang.Nullable;

import java.util.UUID;

/** Writing the sandbox registry: only SandboxService. */
public interface SandboxStoreWriter extends SandboxStoreReader {

    /**
     * Creates a sandbox.
     *
     * @param name its name
     * @param changesetId the changeset applied in it; null for none
     * @param createdBy who started it
     * @return the sandbox
     */
    SandboxRecord create(String name, @Nullable UUID changesetId, UUID createdBy);

    /**
     * Attaches a changeset to an open sandbox; empty when the sandbox wasn't open.
     *
     * @param sandboxId the sandbox
     * @param changesetId the changeset
     * @return the sandbox, or empty
     */
    java.util.Optional<SandboxRecord> attach(UUID sandboxId, UUID changesetId);

    /**
     * Invites a user into a sandbox.
     *
     * @param sandboxId the sandbox
     * @param userId the user
     */
    void addParticipant(UUID sandboxId, UUID userId);

    /**
     * Takes a user out of a sandbox.
     *
     * @param sandboxId the sandbox
     * @param userId the user
     */
    void removeParticipant(UUID sandboxId, UUID userId);

    /**
     * Closes a sandbox; empty when it wasn't open.
     *
     * @param sandboxId the sandbox
     * @param closedBy who closed it
     * @return the sandbox, or empty
     */
    java.util.Optional<SandboxRecord> close(UUID sandboxId, UUID closedBy);
}
