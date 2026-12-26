/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

/**
 * How many of a set of booleans must hold: all, any or none. Used by TotalityPredicate, over predicates, and by Gate,
 * over conditions.
 */
public enum Quantity {
    ANY,
    ALL,
    NONE
}
