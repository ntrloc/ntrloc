/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.sql;

import java.util.Map;

/**
 * A piece of SQL text and the named parameters it binds.
 *
 * @param sql the SQL text
 * @param params the values of its named parameters, by name
 */
public record SqlFragment(String sql, Map<String, Object> params) {

    private static final SqlFragment EMPTY = new SqlFragment("", Map.of());

    /**
     * A fragment with no SQL and no parameters.
     *
     * @return the empty fragment
     */
    public static SqlFragment empty() {
        return EMPTY;
    }
}
