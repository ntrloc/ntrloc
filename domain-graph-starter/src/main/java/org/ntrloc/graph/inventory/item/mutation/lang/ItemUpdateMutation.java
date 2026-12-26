/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * properties is a diff: an absent key leaves that property unchanged, a null value clears it.
 *
 * @param itemId the item
 * @param properties the diff, by property name
 */
public record ItemUpdateMutation(UUID itemId, @Nullable Map<String, Object> properties) implements ItemMutation {
}
