/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One changeset in the registry (docs/ntrloc-changesets-plan.md). createdBy/closedBy are null once that user is
 * deleted. changelogPosition: the live changelog's latest entry when the changeset started; live changes after
 * it are the changeset's to hear about (docs/ntrloc-system-model-notes.md §13.6). revision: bumped by every
 * change to what it holds.
 */
public record ChangesetRecord(UUID id, String name, Status status, UUID createdBy, OffsetDateTime createdAt,
                              UUID closedBy, OffsetDateTime closedAt, long changelogPosition, long revision) {

    public enum Status { OPEN, APPLIED, DISCARDED }
}
