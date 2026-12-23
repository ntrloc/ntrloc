/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.springframework.lang.Nullable;

import java.util.UUID;

/** Writing the sandbox registry: only SandboxService. */
public interface SandboxStoreWriter extends SandboxStoreReader {

    SandboxRecord create(String name, @Nullable UUID changesetId, UUID createdBy);

    /** Attaches a changeset to an open sandbox; empty when the sandbox wasn't open. */
    java.util.Optional<SandboxRecord> attach(UUID sandboxId, UUID changesetId);

    void addParticipant(UUID sandboxId, UUID userId);

    void removeParticipant(UUID sandboxId, UUID userId);

    /** Empty when the sandbox wasn't open. */
    java.util.Optional<SandboxRecord> close(UUID sandboxId, UUID closedBy);
}
