/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.state;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Open transitions (docs/ntrloc-schema-evolution-plan.md steps 3.4, 4.5): written only by Transitions. */
@Repository
public class TransitionStore {

    /** What a transition is about: a property, or a perspective (exactly one), and what opened it. */
    public record Subject(@Nullable UUID propertyId, @Nullable UUID perspectiveId, TransitionKind kind) {

        public static Subject property(UUID propertyId, TransitionKind kind) {
            return new Subject(propertyId, null, kind);
        }

        public static Subject perspective(UUID perspectiveId, TransitionKind kind) {
            return new Subject(null, perspectiveId, kind);
        }

        public UUID id() {
            return propertyId != null ? propertyId : perspectiveId;
        }
    }

    public record Open(UUID id, Subject subject, OffsetDateTime openedAt) {}

    private final JdbcClient jdbcClient;

    public TransitionStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<Open> open() {
        return jdbcClient.sql("SELECT id, property_id, perspective_id, kind, opened_at FROM schema_transition ORDER BY opened_at, id")
                .query((rs, _) -> new Open(rs.getObject("id", UUID.class), new Subject(rs.getObject("property_id", UUID.class),
                        rs.getObject("perspective_id", UUID.class), TransitionKind.valueOf(rs.getString("kind"))),
                        rs.getObject("opened_at", OffsetDateTime.class)))
                .list();
    }

    /** Makes the open transitions exactly these: one ends when its setting does, and a new one opens now. */
    public void keepUp(Set<Subject> transitional) {
        open().stream().filter(t -> !transitional.contains(t.subject()))
                .forEach(t -> jdbcClient.sql("DELETE FROM schema_transition WHERE id = :id").param("id", t.id()).update());
        transitional.forEach(subject -> jdbcClient.sql("""
                        INSERT INTO schema_transition (property_id, perspective_id, kind) VALUES (:property, :perspective, :kind)
                        ON CONFLICT DO NOTHING
                        """).param("property", subject.propertyId()).param("perspective", subject.perspectiveId())
                .param("kind", subject.kind().name()).update());
    }
}
