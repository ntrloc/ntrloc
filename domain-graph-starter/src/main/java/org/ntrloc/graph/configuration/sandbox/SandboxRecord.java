/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.springframework.lang.Nullable;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One sandbox in the registry (docs/ntrloc-changesets-plan.md): an environment overlaying live, with the changeset
 * applied in it (none: live as it is). createdBy/closedBy are null once that user is deleted.
 */
public record SandboxRecord(UUID id, String name, @Nullable UUID changesetId, Status status, UUID createdBy, OffsetDateTime createdAt,
                            UUID closedBy, OffsetDateTime closedAt) {

    public enum Status { OPEN, CLOSED }
}
