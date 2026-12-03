package org.ntrloc.graph.changeset;

import org.ntrloc.graph.principal.NtrlocPrincipal;

import java.util.UUID;

/**
 * Where a changeset request operates: an open changeset, and the admin working in it. A controller under
 * /api/changesets/{changesetId}/... takes this as a parameter; ChangesetScopeResolver makes one only for an
 * admin and an open changeset, so holding one is proof of access (docs/ntrloc-system-model-notes.md §9.1).
 */
public record ChangesetScope(ChangesetRecord changeset, NtrlocPrincipal user) {

    public UUID changesetId() {
        return changeset.id();
    }
}
