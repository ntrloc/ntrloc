/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.util.UUID;

/**
 * Register's own endpoint shape, kept independent of ledger.ItemLinkEndpoint per the partition isolation invariant
 * (register must never import from the ledger package).
 *
 * @param perspectiveId the perspective, on the item's type
 * @param itemId the item
 */
public record RegisterLinkEndpoint(UUID perspectiveId, UUID itemId) {
}
