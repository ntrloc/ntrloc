/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

/**
 * How a date is compared: before and after rather than greater and less, the narrower terms an admin reads naturally.
 */
public enum DateComparisonOperator {
    /** On the date. */
    EQUALS,

    /** Not on the date. */
    NOT_EQUALS,

    /** Before the date. */
    BEFORE,

    /** After the date. */
    AFTER,

    /** Between the date and valueTo, both included. */
    BETWEEN
}
