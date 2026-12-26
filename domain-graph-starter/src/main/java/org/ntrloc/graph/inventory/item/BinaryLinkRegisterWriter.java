/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.util.Map;
import java.util.UUID;

/** Staging, committing and removing item–binary links, as item links are (LedgerRegisterCoordinator). See BinaryLinkRegister. */
public interface BinaryLinkRegisterWriter {

    /**
     * Stages a new link.
     *
     * @param linkId the link
     * @param linkTypeId its type
     * @param perspectiveId the perspective the item holds the binary through
     * @param itemId the item
     * @param binaryId the binary
     * @param properties its properties, by property id
     * @param staging the transaction staging it
     */
    void stageCreate(UUID linkId, UUID linkTypeId, UUID perspectiveId, UUID itemId, UUID binaryId, Map<UUID, Object> properties,
                     StagingContext staging);

    /**
     * A new version of the link with the diff applied (a null value clears a property).
     *
     * @param linkId the link
     * @param propertiesDiff the diff, by property id
     * @param staging the transaction staging it
     */
    void stageUpdate(UUID linkId, Map<UUID, Object> propertiesDiff, StagingContext staging);

    /**
     * Commits a staged link.
     *
     * @param linkId the link
     * @param transactionId the transaction
     * @param commitId the commit
     */
    void commit(UUID linkId, UUID transactionId, UUID commitId);

    /**
     * Deletes a link.
     *
     * @param linkId the link
     */
    void delete(UUID linkId);

    /**
     * The transaction's staged links, removed; before its staged items, which they refer to.
     *
     * @param transactionId the transaction
     */
    void abort(UUID transactionId);
}
