/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

/**
 * What a projection response shows for a createdBy/updatedBy field (ProjectedItem, ProjectedLink) -- resolved from the
 * register row's own stored UUID (security_user.id) at projection-assembly time, batched across the whole page
 * (ProjectedUserInfoEnricher), never one lookup per row.
 *
 * @param email the user's email
 */
public record UserInfo(String email) {}
