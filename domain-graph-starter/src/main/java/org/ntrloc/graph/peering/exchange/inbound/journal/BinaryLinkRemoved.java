/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;


/**
 * A received binary link goes: the source detached the binary, or the copy went. The binary stays while anything else
 * holds it.
 *
 * @param origin the binary link's origin
 */
public record BinaryLinkRemoved(ForeignOrigin origin) implements JournalEntry {
}
