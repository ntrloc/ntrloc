/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.sql;

/** How a stored value compares: as text, or cast to one of these. */
public enum ValueType { TEXT, INTEGER, DECIMAL, DATE, DATETIME, BOOLEAN }
