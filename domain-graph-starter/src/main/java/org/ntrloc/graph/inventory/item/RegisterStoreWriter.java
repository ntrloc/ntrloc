/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Writing the register: staging at prepare, committing or aborting, deletes, and category postings. Only the
 * ledger/register coordinator holds this: it keeps the register consistent with the ledger
 * (docs/ntrloc-architecture-rationalization.md §2). See RegisterStore for each method.
 */
public interface RegisterStoreWriter {

    UUID stageItemCreate(UUID itemId, UUID itemTypeId, Map<UUID, Object> properties, Map<UUID, UUID> initialStates,
                         StagingContext staging);

    UUID stageItemChange(UUID itemId, Map<UUID, Object> propertiesDiff, Map<UUID, UUID> stateChanges,
                         Set<UUID> stateMachinesEnded, StagingContext staging);

    UUID stageLinkCreate(UUID linkId, UUID linkTypeId, RegisterLinkEndpoint endpointA, RegisterLinkEndpoint endpointB,
                         Map<UUID, Object> properties, StagingContext staging);

    UUID stageLinkUpdate(UUID linkId, Map<UUID, Object> propertiesDiff, StagingContext staging);

    void commitItem(UUID itemId, UUID transactionId, UUID commitId);

    void commitLink(UUID linkId, UUID transactionId, UUID commitId);

    void deleteItem(UUID itemId);

    void deleteLink(UUID linkId);

    void postItemCategoryAdd(UUID itemId, UUID categoryId);

    void postItemCategoryRemove(UUID itemId, UUID categoryId);

    void abort(UUID transactionId);
}
