/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

import java.util.UUID;

/**
 * One end of a link.
 *
 * @param perspectiveId the perspective, on the item's type
 * @param itemId the item
 */
public record ItemLinkEndpoint(UUID perspectiveId, UUID itemId) {
}
