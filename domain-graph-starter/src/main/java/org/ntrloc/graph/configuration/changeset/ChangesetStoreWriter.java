/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.changeset.ChangesetRecord.Status;

import java.util.Optional;
import java.util.UUID;

/** Writing the changeset registry: only ChangesetService. */
public interface ChangesetStoreWriter extends ChangesetStoreReader {

    ChangesetRecord create(String name, UUID createdBy, long changelogPosition);

    /** Locks an open changeset until the caller's transaction ends. Empty when it isn't open. */
    Optional<ChangesetRecord> lockOpen(UUID id);

    /** Empty when the changeset wasn't open (already closed, or no such changeset). */
    Optional<ChangesetRecord> close(UUID id, Status status, UUID closedBy);

    /**
     * Records a change to what an open changeset holds, moving its revision on and locking its row until the caller's
     * transaction ends; the new revision, or empty when it isn't open.
     */
    java.util.OptionalLong bumpRevision(UUID id);

    /** Moves an element's version on (from 1 for its first change); the new version. */
    long bumpElementVersion(UUID changesetId, String elementKey);

    /** Gives a (new) changeset an element's version, as a clone takes its original's. */
    void putElementVersion(UUID changesetId, String elementKey, long version);
}
