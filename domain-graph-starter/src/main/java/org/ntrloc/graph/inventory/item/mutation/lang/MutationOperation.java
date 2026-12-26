/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

/** What a mutation does to an item. */
public enum MutationOperation {
    /** Creates an item. */
    CREATE,

    /** Changes an item. */
    UPDATE,

    /** Deletes an item. */
    DELETE
}
