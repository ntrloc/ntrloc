/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * What every row staged by one prepare() shares: its transaction, who made the change, and when.
 *
 * @param transactionId the transaction
 * @param actorUserId who made the change
 * @param createdDate when
 */
public record StagingContext(UUID transactionId, UUID actorUserId, OffsetDateTime createdDate) {
}
