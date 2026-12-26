/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;


/**
 * This domain gave the item back: the relationship it came over ended, so the proxy is gone and the journal entries
 * that carried its data are purged. The counterpart of ProxyReclaimed, where the origin takes it back; like that, this
 * is all that remains, and it carries no data.
 *
 * @param origin the foreign item
 */
public record ProxyReleased(ForeignOrigin origin) implements JournalEntry {
}
