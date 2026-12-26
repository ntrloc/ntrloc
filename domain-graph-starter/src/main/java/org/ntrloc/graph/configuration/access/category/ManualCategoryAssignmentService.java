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

/**
 * Applies and removes categories by hand, ledgered like any change but outside mutation validation; who and why are
 * both required. Items only.
 */
@Service
public class ManualCategoryAssignmentService {

    private final LedgerRegisterCoordinator coordinator;

    /**
     * Creates the service.
     *
     * @param coordinator ledgers the change
     */
    public ManualCategoryAssignmentService(LedgerRegisterCoordinator coordinator) {
        this.coordinator = coordinator;
    }

    /**
     * Adds a category to an item by hand, with why.
     *
     * @param itemId the item
     * @param categoryId the category
     * @param principal who makes it
     * @param reason why
     */
    @PreAuthorize("#principal != null")
    public void addItemCategory(UUID itemId, UUID categoryId, NtrlocPrincipal principal, String reason) {
        commit(List.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(), Set.of(), Set.of(manual(categoryId, principal.id(), reason)), Set.of())), principal);
    }

    /**
     * Removes a category from an item by hand, with why.
     *
     * @param itemId the item
     * @param categoryId the category
     * @param principal who makes it
     * @param reason why
     */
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
