/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound.journal;

import org.ntrloc.graph.peering.ForeignOrigin;


/**
 * A received link goes: its source removed it, or an item at one of its ends went (reclaimed, withdrawn or released).
 * What was received about it is purged, leaving this.
 *
 * @param origin the link's origin
 */
public record LinkRemoved(ForeignOrigin origin) implements JournalEntry {
}
