/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.Delivery;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;

/**
 * peering_inbound_refusal (V1_0_0_1__baseline.sql): what this domain, as a target, has refused from its sources
 * (InboundRefusalService).
 */
public class InboundRefusalStore {

    /** What a refusal is about. */
    public enum Level {
        /** A refused message about a type or link type. */
        TYPE,

        /** A refused message about an item, a link or a binary. */
        ITEM
    }

    /**
     * A refusal standing.
     *
     * @param relationshipId the relationship
     * @param about the type or item it's about, by its id at the source
     * @param level whether that's a type or an item
     * @param originTypeId the type's id at the source
     * @param typeName the type's name, if known
     * @param reason why, as a code
     * @param text why, in words for an admin
     * @param since when it was first refused
     */
    public record Refusal(UUID relationshipId, UUID about, Level level, UUID originTypeId, @Nullable String typeName, Delivery.Reason reason, String text,
                   Instant since) {
    }

    private static final String ABOUT = "about";

    private final JdbcClient jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the SQL
     */
    public InboundRefusalStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Saves a refusal, replacing one about the same thing. True if anything changed. */
    boolean save(UUID relationshipId, UUID about, Level level, UUID originTypeId, @Nullable String typeName, Delivery.Reason reason, String text) {
        return jdbc.sql("""
                INSERT INTO peering_inbound_refusal (inbound_id, about, level, origin_type_id, type_name, reason, text)
                VALUES (:id, :about, :level, :type, :name, :reason, :text)
                ON CONFLICT (inbound_id, about) DO UPDATE SET reason = EXCLUDED.reason, text = EXCLUDED.text, type_name = EXCLUDED.type_name
                WHERE peering_inbound_refusal.reason IS DISTINCT FROM EXCLUDED.reason OR peering_inbound_refusal.text IS DISTINCT FROM EXCLUDED.text
                """).param("id", relationshipId).param(ABOUT, about).param("level", level.name()).param("type", originTypeId)
                .param("name", typeName).param("reason", reason.name()).param("text", text).update() > 0;
    }

    /** Removes the refusal about a thing. True if there was one. */
    boolean remove(UUID relationshipId, UUID about) {
        return jdbc.sql("DELETE FROM peering_inbound_refusal WHERE inbound_id = :id AND about = :about")
                .param("id", relationshipId).param(ABOUT, about).update() > 0;
    }

    List<Refusal> all() {
        return jdbc.sql("SELECT * FROM peering_inbound_refusal ORDER BY since").query((rs, _) -> new Refusal(rs.getObject("inbound_id", UUID.class),
                rs.getObject(ABOUT, UUID.class), Level.valueOf(rs.getString("level")), rs.getObject("origin_type_id", UUID.class),
                rs.getString("type_name"), Delivery.Reason.valueOf(rs.getString("reason")), rs.getString("text"),
                rs.getObject("since", OffsetDateTime.class).toInstant())).list();
    }
}
