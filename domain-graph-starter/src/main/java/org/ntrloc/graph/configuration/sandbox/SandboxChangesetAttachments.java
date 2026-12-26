/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.ntrloc.graph.configuration.changeset.ChangesetAttachments;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/** Answers the changeset package's question of where a changeset is attached, from the sandbox registry. */
@Component
public class SandboxChangesetAttachments implements ChangesetAttachments {

    private final SandboxStoreReader store;

    /**
     * Creates the attachments.
     *
     * @param store the sandbox registry
     */
    public SandboxChangesetAttachments(SandboxStoreReader store) {
        this.store = store;
    }

    @Override
    public Optional<Attachment> attachmentOf(UUID changesetId) {
        return store.findOpenShowing(changesetId).map(s -> new Attachment(s.id(), s.name()));
    }

    @Override
    public Optional<UUID> changesetIn(UUID sandboxId) {
        return store.find(sandboxId).filter(s -> s.status() == SandboxRecord.Status.OPEN).map(SandboxRecord::changesetId);
    }
}
