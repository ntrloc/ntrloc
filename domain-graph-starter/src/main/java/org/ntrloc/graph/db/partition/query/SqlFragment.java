package org.ntrloc.graph.db.partition.query;

import java.util.Map;

/** A piece of SQL text and the named parameters it binds. */
public record SqlFragment(String sql, Map<String, Object> params) {

    private static final SqlFragment EMPTY = new SqlFragment("", Map.of());

    public static SqlFragment empty() {
        return EMPTY;
    }
}
