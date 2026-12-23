/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.util.UUID;

/**
 * A binary's description changed: its known properties, or its extracted or derived metadata, were written. Not a
 * BinaryContentEvent (which asks for extraction): this is what extraction, or a peer, leaves behind. Peering listens,
 * to send the description again to where the binary was sent (materialized-proxies-design §9.10).
 */
public record BinaryDescribed(UUID binaryId) {
}
