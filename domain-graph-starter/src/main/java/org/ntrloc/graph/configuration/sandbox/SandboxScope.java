/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * Where a sandbox request operates: an open sandbox, and the user, who may work in it. A controller under
 * /api/sandbox/{sandboxId}/... takes this as a parameter; SandboxScopeResolver makes one only after checking the user
 * may enter the sandbox (an admin, or a participant), so holding one is proof of access.
 *
 * @param sandbox the sandbox
 * @param user the user
 */
public record SandboxScope(SandboxRecord sandbox, NtrlocPrincipal user) {

    /**
     * The sandbox's id.
     *
     * @return the id
     */
    public UUID sandboxId() {
        return sandbox.id();
    }

    /**
     * The same sandbox, for a user an admin acts for (On-Behalf-Of): what the sandbox shows them. Entering the
     * sandbox was checked for the admin.
     *
     * @param actedFor the user acted for
     * @return the scope
     */
    public SandboxScope actingFor(NtrlocPrincipal actedFor) {
        return new SandboxScope(sandbox, actedFor);
    }

    /**
     * The changeset applied in the sandbox; null: none.
     *
     * @return the changeset's id, or null
     */
    @Nullable
    public UUID changesetId() {
        return sandbox.changesetId();
    }
}
