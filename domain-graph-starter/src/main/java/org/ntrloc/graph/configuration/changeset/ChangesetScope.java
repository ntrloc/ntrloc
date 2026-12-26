/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Where a changeset request operates: an open changeset, the admin working in it, and where it was addressed from: a
 * detached changeset from live (/api/changesets/{changesetId}/..., sandboxId null), an attached one through its sandbox
 * (/api/sandbox/{sandboxId}/changeset/...). ChangesetScopeResolver makes one only for an admin and an open changeset,
 * so holding one is proof of access.
 *
 * @param changeset the changeset
 * @param user the admin
 * @param sandboxId the sandbox it was addressed through; null from live
 */
public record ChangesetScope(ChangesetRecord changeset, NtrlocPrincipal user, @Nullable UUID sandboxId) {

    /**
     * The changeset's id.
     *
     * @return the id
     */
    public UUID changesetId() {
        return changeset.id();
    }
}
