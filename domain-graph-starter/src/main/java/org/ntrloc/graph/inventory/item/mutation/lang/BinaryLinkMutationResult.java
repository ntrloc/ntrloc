/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

public record BinaryLinkMutationResult(UUID linkId, MutationOperation operation) {
}
