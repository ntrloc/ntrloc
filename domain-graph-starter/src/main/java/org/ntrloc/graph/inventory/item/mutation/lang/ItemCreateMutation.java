/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import org.springframework.lang.Nullable;

import java.util.Map;

/**
 * A new item. Its type is named, not given by id: clients never see internal schema ids.
 *
 * @param refId a tag the request's link mutations can name the item by before it has an id; optional
 * @param itemTypeName its type, by name
 * @param properties its values, by property name
 */
public record ItemCreateMutation(@Nullable String refId, String itemTypeName, @Nullable Map<String, Object> properties) implements ItemMutation {
}
