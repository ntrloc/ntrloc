/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;

/** peering_self: this domain's name and URL for peers, one row or none. */
public class PeeringSelfStore {

    private final JdbcClient jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the SQL
     */
    public PeeringSelfStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * This domain's name and URL, if set.
     *
     * @return them, or empty
     */
    public Optional<PeeringSelfRecord> current() {
        return jdbc.sql("""
                SELECT s.name, s.url, s.changed_at, u.display_name FROM peering_self s LEFT JOIN security_user u ON u.id = s.changed_by
                """).query((rs, _) -> new PeeringSelfRecord(rs.getString("name"), rs.getString("url"),
                rs.getTimestamp("changed_at").toInstant(), rs.getString("display_name"))).optional();
    }

    void save(String name, String url, UUID by) {
        jdbc.sql("""
                INSERT INTO peering_self (only_one, name, url, changed_at, changed_by) VALUES (true, :name, :url, now(), :by)
                ON CONFLICT (only_one) DO UPDATE SET name = EXCLUDED.name, url = EXCLUDED.url, changed_at = now(), changed_by = EXCLUDED.changed_by
                """).param("name", name).param("url", url).param("by", by).update();
    }

    void remove() {
        jdbc.sql("DELETE FROM peering_self").update();
    }
}
