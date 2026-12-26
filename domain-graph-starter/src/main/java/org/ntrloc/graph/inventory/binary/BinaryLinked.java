/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.util.UUID;

/**
 * The system linked two binaries (a rendition to its original, a keyframe to its video), inside the writing
 * transaction. Peering listens, to send the link with copies.
 *
 * @param linkId the link
 * @param binaryA one end
 * @param binaryB the other end
 */
public record BinaryLinked(UUID linkId, UUID binaryA, UUID binaryB) {
}
