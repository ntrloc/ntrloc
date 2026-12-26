/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

/**
 * An item created in the same request, by its refId.
 *
 * @param refId the refId
 */
public record NewItemReference(String refId) implements ItemReference {
}
