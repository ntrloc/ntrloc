/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.util.Map;
import java.util.UUID;

/** Staging, committing and removing item–binary links, as item links are (LedgerRegisterCoordinator). See BinaryLinkRegister. */
public interface BinaryLinkRegisterWriter {

    void stageCreate(UUID linkId, UUID linkTypeId, UUID perspectiveId, UUID itemId, UUID binaryId, Map<UUID, Object> properties,
                     StagingContext staging);

    /** A new version of the link with the diff applied (a null value clears a property). */
    void stageUpdate(UUID linkId, Map<UUID, Object> propertiesDiff, StagingContext staging);

    void commit(UUID linkId, UUID transactionId, UUID commitId);

    void delete(UUID linkId);

    /** The transaction's staged links, removed; before its staged items, which they refer to. */
    void abort(UUID transactionId);
}
