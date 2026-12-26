/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

/**
 * Deletes an item, with its links.
 *
 * @param itemId the item
 */
public record ItemDeleteMutation(UUID itemId) implements ItemMutation {
}
