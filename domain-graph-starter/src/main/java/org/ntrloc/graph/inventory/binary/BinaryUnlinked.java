/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.util.UUID;

/**
 * A link between two binaries was removed (unlinked, or replaced as what it led to was made again), inside the writing transaction.
 *
 * @param linkId the link
 */
public record BinaryUnlinked(UUID linkId) {
}
