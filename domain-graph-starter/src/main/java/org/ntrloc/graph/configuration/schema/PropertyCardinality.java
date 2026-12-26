/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

/** How many values a property holds. */
public enum PropertyCardinality {
    /** One value. */
    SINGLE,

    /** Values in order, repeats allowed. */
    LIST,

    /** Values with no repeats. */
    SET
}
