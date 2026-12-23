/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import java.util.Optional;
import java.util.UUID;

/**
 * Which sandbox, if any, a changeset is attached to (docs/ntrloc-changesets-plan.md Phase 5). An attached changeset
 * is its sandbox's configuration, and is worked on only there (/api/sandbox/{sandboxId}/changeset/...); a detached
 * one only from live (/api/changesets/{changesetId}/...). Implemented where sandboxes are kept, so the changeset
 * package asks without depending on it.
 */
public interface ChangesetAttachments {

    record Attachment(UUID sandboxId, String sandboxName) {}

    /** The open sandbox the changeset is attached to; empty while detached. */
    Optional<Attachment> attachmentOf(UUID changesetId);

    /** The changeset attached to an open sandbox; empty when it has none, or isn't open. */
    Optional<UUID> changesetIn(UUID sandboxId);
}
