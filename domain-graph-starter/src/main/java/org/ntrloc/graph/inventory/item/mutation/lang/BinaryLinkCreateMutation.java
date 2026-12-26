/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * The item (existing, or created in the same request) holds the binary through its type's binary link {@code perspectiveName}.
 *
 * @param item the item
 * @param perspectiveName the binary link
 * @param binaryId the binary
 * @param properties the link's properties, by name
 */
public record BinaryLinkCreateMutation(ItemReference item, String perspectiveName, UUID binaryId,
                                       @Nullable Map<String, Object> properties) implements BinaryLinkMutation {
}
