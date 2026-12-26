/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.sql;

/**
 * Which records to return: {@code limit} of them, after skipping {@code offset}.
 *
 * @param offset how many records to skip
 * @param limit how many records to return at most
 */
public record Page(int offset, int limit) {}
