/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One sandbox in the registry: an environment overlaying live, with the changeset applied in it (none: live as it is).
 * createdBy/closedBy are null once that user is deleted.
 *
 * @param id the sandbox
 * @param name its name
 * @param changesetId the changeset applied in it; null for none
 * @param status open or closed
 * @param createdBy who started it
 * @param createdAt when
 * @param closedBy who closed it
 * @param closedAt when
 */
public record SandboxRecord(UUID id, String name, @Nullable UUID changesetId, Status status, UUID createdBy, OffsetDateTime createdAt,
                            UUID closedBy, OffsetDateTime closedAt) {

    /** How a sandbox stands. */
    public enum Status {
        /** In use. */
        OPEN,

        /** Closed. */
        CLOSED
    }
}
