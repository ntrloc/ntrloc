/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One changeset in the registry. createdBy/closedBy are null once that user is deleted. changelogPosition: the live
 * changelog's latest entry when the changeset started; live changes after it are the changeset's to hear about.
 * revision: bumped by every change to what it holds.
 *
 * @param id the changeset
 * @param name its name
 * @param status open, applied or discarded
 * @param createdBy who started it
 * @param createdAt when
 * @param closedBy who applied or discarded it
 * @param closedAt when
 * @param changelogPosition the live changelog's latest entry when it started
 * @param revision moves on with every change to what it holds
 */
public record ChangesetRecord(UUID id, String name, Status status, UUID createdBy, OffsetDateTime createdAt,
                              UUID closedBy, OffsetDateTime closedAt, long changelogPosition, long revision) {

    /** How a changeset stands. */
    public enum Status {
        /** Being worked on. */
        OPEN,

        /** Applied to live. */
        APPLIED,

        /** Thrown away. */
        DISCARDED
    }
}
