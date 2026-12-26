/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import org.springframework.lang.Nullable;

import java.util.Map;

/**
 * A new link from {@code item}, by its type's name for the link ({@code perspectiveName}), to {@code target}. A perspective name is
 * unique per item type, so it names one link type and so its far end; the target takes that end. Either item may be
 * existing or created in the same request.
 *
 * @param item the item it's from
 * @param perspectiveName the item type's name for the link
 * @param target the item it's to
 * @param properties the link's properties, by name
 */
public record ItemLinkCreateMutation(ItemReference item, String perspectiveName, ItemReference target,
                                 @Nullable Map<String, Object> properties) implements ItemLinkMutation {
}
