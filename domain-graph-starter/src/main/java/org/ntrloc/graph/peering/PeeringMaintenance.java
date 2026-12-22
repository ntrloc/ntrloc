package org.ntrloc.graph.peering;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

/**
 * Peering taken down on purpose, here (docs/ntrloc-operational-problems-design.md §3.3, core repo): while it's on,
 * every peer's request is answered 503 with until when and why, so peers show a notice rather than an alarm, keep what
 * they'd send, and come back at that time. Stored, so every node answers alike and a restart keeps it.
 */
class PeeringMaintenance {

    record Notice(@Nullable Instant until, @Nullable String note, Instant since, @Nullable String setBy) {
    }

    private static final String UNTIL = "until";

    private final JdbcClient jdbc;

    PeeringMaintenance(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Notice> current() {
        return jdbc.sql("""
                SELECT m.until, m.note, m.since, u.display_name FROM peering_maintenance m LEFT JOIN security_user u ON u.id = m.set_by
                """).query((rs, row) -> {
            OffsetDateTime until = rs.getObject(UNTIL, OffsetDateTime.class);
            return new Notice(until == null ? null : until.toInstant(), rs.getString("note"), rs.getObject("since", OffsetDateTime.class).toInstant(),
                    rs.getString("display_name"));
        }).optional();
    }

    void begin(@Nullable Instant until, @Nullable String note, UUID by) {
        jdbc.sql("""
                INSERT INTO peering_maintenance (only_one, until, note, since, set_by) VALUES (true, :until, :note, now(), :by)
                ON CONFLICT (only_one) DO UPDATE SET until = EXCLUDED.until, note = EXCLUDED.note, set_by = EXCLUDED.set_by
                """).param(UNTIL, until == null ? null : OffsetDateTime.ofInstant(until, ZoneOffset.UTC))
                .param("note", note == null || note.isBlank() ? null : note.strip()).param("by", by).update();
    }

    void end() {
        jdbc.sql("DELETE FROM peering_maintenance").update();
    }

    /** Answers every peer 503 while maintenance is on. Behind response signing, so a peer can trust the notice. */
    static final class Filter extends OncePerRequestFilter {
        private final PeeringMaintenance maintenance;
        private final ObjectMapper objectMapper;

        Filter(PeeringMaintenance maintenance, ObjectMapper objectMapper) {
            this.maintenance = maintenance;
            this.objectMapper = objectMapper;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            var notice = maintenance.current();
            if (notice.isEmpty()) {
                chain.doFilter(request, response);
                return;
            }
            Map<String, Object> said = new LinkedHashMap<>();
            if (notice.get().until() != null) said.put(UNTIL, notice.get().until().toString());
            if (notice.get().note() != null) said.put("note", notice.get().note());
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType("application/json");
            if (notice.get().until() != null) {
                long seconds = Math.max(1, notice.get().until().getEpochSecond() - Instant.now().getEpochSecond());
                response.setHeader("Retry-After", Long.toString(seconds));
            }
            response.getWriter().write(objectMapper.writeValueAsString(Map.of("message", "Down for maintenance", "maintenance", said)));
        }
    }
}
