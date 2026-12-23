/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

/**
 * Which binaries the caller could attach through one of an item type's binary links: those items already hold that the
 * caller may see, and those they uploaded, of the type or trait the binary link accepts,
 * newest first, a page of them (offset from 0, limit at most 200, 50 when not given).
 */
public record AttachableBinariesSpec(String itemTypeName, String binaryLink, @Nullable Integer offset,
                                     @Nullable Integer limit) {
}
