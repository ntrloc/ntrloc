/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

/**
 * A binary stored already.
 *
 * @param id the binary
 */
public record IdBinaryReference(UUID id) implements BinaryReference {
}
