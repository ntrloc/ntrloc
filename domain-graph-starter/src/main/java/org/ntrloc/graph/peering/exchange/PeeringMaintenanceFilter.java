/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.ntrloc.graph.configuration.peering.PeeringMaintenanceStore;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

/** Answers every peer 503 while maintenance is on. Behind response signing, so a peer can trust the notice. */
public final class PeeringMaintenanceFilter extends OncePerRequestFilter {
    private final PeeringMaintenanceStore maintenance;
    private final ObjectMapper objectMapper;

    /**
     * Creates the filter.
     *
     * @param maintenance whether this domain is down for maintenance
     * @param objectMapper writes the answer
     */
    public PeeringMaintenanceFilter(PeeringMaintenanceStore maintenance, ObjectMapper objectMapper) {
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
        if (notice.get().until() != null) said.put("until", notice.get().until().toString());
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
