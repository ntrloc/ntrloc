/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import java.util.Optional;
import java.util.UUID;

/**
 * Which sandbox, if any, a changeset is attached to. An attached changeset is its sandbox's configuration, and is
 * worked on only there (/api/sandbox/{sandboxId}/changeset/...); a detached one only from live
 * (/api/changesets/{changesetId}/...). Implemented where sandboxes are kept, so the changeset package asks without
 * depending on it.
 */
public interface ChangesetAttachments {

    /**
     * The open sandbox a changeset is attached to.
     *
     * @param sandboxId the sandbox
     * @param sandboxName its name
     */
    record Attachment(UUID sandboxId, String sandboxName) {}

    /**
     * The open sandbox the changeset is attached to; empty while detached.
     *
     * @param changesetId the changeset
     * @return the attachment, or empty
     */
    Optional<Attachment> attachmentOf(UUID changesetId);

    /**
     * The changeset attached to an open sandbox; empty when it has none, or isn't open.
     *
     * @param sandboxId the sandbox
     * @return the changeset's id, or empty
     */
    Optional<UUID> changesetIn(UUID sandboxId);
}
