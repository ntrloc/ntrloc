/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * What the caller may do with an item or link. edit is shaped like the properties: at each level, "scalars" lists the
 * writable leaves (or "*" for all) and "groups" the groups with something writable; what's absent isn't writable. An
 * admin gets the same shape, fully filled. createLinks: perspectives a new link may start from on this item; advisory,
 * never on a link.
 *
 * @param edit the writable properties, shaped like the properties
 * @param delete whether the caller may delete it
 * @param createLinks perspectives a new link may start from; advisory, never on a link
 */
public record ProjectedItemPermissions(@Nullable Map<String, Object> edit, boolean delete, @Nullable List<String> createLinks) {}
