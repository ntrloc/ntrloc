/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

/**
 * refId is null unless this result is for a create that supplied one -- the caller's only way to learn the real id
 * assigned to a refId-tagged create.
 *
 * @param refId the create's refId, if it gave one
 * @param itemId the item
 * @param operation what was done to it
 */
public record ItemMutationResult(String refId, UUID itemId, MutationOperation operation) {
}
