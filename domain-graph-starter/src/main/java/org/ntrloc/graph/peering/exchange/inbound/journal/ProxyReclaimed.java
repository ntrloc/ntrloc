/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;


/**
 * The origin took its item back: the proxy is gone and the journal entries that carried its data are purged. This is
 * all that remains, and it carries no data.
 *
 * @param origin the foreign item
 */
public record ProxyReclaimed(ForeignOrigin origin) implements JournalEntry {
}
