/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

/**
 * A prepared transaction committed. Just its id: commit works from that alone.
 *
 * @param transactionId the transaction
 */
public record CommitResponse(UUID transactionId) {
}
