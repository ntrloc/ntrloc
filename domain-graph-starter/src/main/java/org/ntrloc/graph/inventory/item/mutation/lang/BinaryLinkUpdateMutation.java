/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * Changes an item–binary link's properties: a diff, by name.
 *
 * @param linkId the link
 * @param properties the diff
 */
public record BinaryLinkUpdateMutation(UUID linkId, @Nullable Map<String, Object> properties) implements BinaryLinkMutation {
}
