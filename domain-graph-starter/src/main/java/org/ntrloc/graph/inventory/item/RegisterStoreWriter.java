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
 * ledger/register coordinator holds this: it keeps the register consistent with the ledger. See RegisterStore for each
 * method.
 */
public interface RegisterStoreWriter {

    /**
     * Stages a new item.
     *
     * @param itemId the item
     * @param itemTypeId its type
     * @param properties its values, by property id
     * @param initialStates its states, by state machine id
     * @param staging the transaction staging it
     * @return its register row's id
     */
    UUID stageItemCreate(UUID itemId, UUID itemTypeId, Map<UUID, Object> properties, Map<UUID, UUID> initialStates,
                         StagingContext staging);

    /**
     * Stages a new version of an item.
     *
     * @param itemId the item
     * @param propertiesDiff the diff, by property id
     * @param stateChanges its new states, by state machine id
     * @param stateMachinesEnded the state machines it left
     * @param staging the transaction staging it
     * @return the new register row's id
     */
    UUID stageItemChange(UUID itemId, Map<UUID, Object> propertiesDiff, Map<UUID, UUID> stateChanges,
                         Set<UUID> stateMachinesEnded, StagingContext staging);

    /**
     * Stages a new link.
     *
     * @param linkId the link
     * @param linkTypeId its type
     * @param endpointA one end
     * @param endpointB the other end
     * @param properties its values, by property id
     * @param staging the transaction staging it
     * @return its register row's id
     */
    UUID stageLinkCreate(UUID linkId, UUID linkTypeId, RegisterLinkEndpoint endpointA, RegisterLinkEndpoint endpointB,
                         Map<UUID, Object> properties, StagingContext staging);

    /**
     * Stages a new version of a link.
     *
     * @param linkId the link
     * @param propertiesDiff the diff, by property id
     * @param staging the transaction staging it
     * @return the new register row's id
     */
    UUID stageLinkUpdate(UUID linkId, Map<UUID, Object> propertiesDiff, StagingContext staging);

    /**
     * Commits an item's staged row, replacing the row it supersedes.
     *
     * @param itemId the item
     * @param transactionId the transaction
     * @param commitId the commit
     */
    void commitItem(UUID itemId, UUID transactionId, UUID commitId);

    /**
     * Commits a link's staged row, replacing the row it supersedes.
     *
     * @param linkId the link
     * @param transactionId the transaction
     * @param commitId the commit
     */
    void commitLink(UUID linkId, UUID transactionId, UUID commitId);

    /**
     * Deletes an item.
     *
     * @param itemId the item
     */
    void deleteItem(UUID itemId);

    /**
     * Deletes a link.
     *
     * @param linkId the link
     */
    void deleteLink(UUID linkId);

    /**
     * Adds a category to an item.
     *
     * @param itemId the item
     * @param categoryId the category
     */
    void postItemCategoryAdd(UUID itemId, UUID categoryId);

    /**
     * Removes a category from an item.
     *
     * @param itemId the item
     * @param categoryId the category
     */
    void postItemCategoryRemove(UUID itemId, UUID categoryId);

    /**
     * Discards a transaction's staged rows.
     *
     * @param transactionId the transaction
     */
    void abort(UUID transactionId);
}
