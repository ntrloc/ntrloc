/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.ManuallyAppliedCategory;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Minimal, direct category assignment -- ledgered and posted to the register like any other
// mutation, but deliberately decoupled from the mutation-validation pipeline and from *how*
// categories get assigned automatically (see the category decision pipeline / PipelineAppliedCategory for
// that). Every category change made through this service is manual by construction --
// ManuallyAppliedCategory requires both who did it and why, so both are required parameters here too.
//
// Items only -- categories never apply to links (see docs/ntrloc-marker-admin-ui-design-notes.md,
// "Decision: categories apply to items only").
//
// Takes a real NtrlocPrincipal, not a bare user id -- same reasoning as every other top-level
// principal-accepting method (docs/ntrloc-principal-enforcement-plan.md, Part C): the coordinator
// itself never reads SecurityContextHolder, so whoever calls this must already hold a resolved
// principal. principal.id() feeds both the ledger entry's own created_by (Part E) and
// ManuallyAppliedCategory's own payload-level userId.
@Service
public class ManualCategoryAssignmentService {

    private final LedgerRegisterCoordinator coordinator;

    public ManualCategoryAssignmentService(LedgerRegisterCoordinator coordinator) {
        this.coordinator = coordinator;
    }

    @PreAuthorize("#principal != null")
    public void addItemCategory(UUID itemId, UUID categoryId, NtrlocPrincipal principal, String reason) {
        commit(List.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(), Set.of(), Set.of(manual(categoryId, principal.id(), reason)), Set.of())), principal);
    }

    @PreAuthorize("#principal != null")
    public void removeItemCategory(UUID itemId, UUID categoryId, NtrlocPrincipal principal, String reason) {
        commit(List.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(), Set.of(), Set.of(), Set.of(manual(categoryId, principal.id(), reason)))), principal);
    }

    private ManuallyAppliedCategory manual(UUID categoryId, UUID actorUserId, String reason) {
        return new ManuallyAppliedCategory(categoryId, actorUserId, reason);
    }

    private void commit(List<LedgerEntry> entries, NtrlocPrincipal principal) {
        UUID transactionId = UUID.randomUUID();
        UUID commitId = UUID.randomUUID();
        coordinator.prepare(entries, transactionId, principal.id(), OffsetDateTime.now(ZoneOffset.UTC));
        coordinator.commit(transactionId, commitId);
    }
}
