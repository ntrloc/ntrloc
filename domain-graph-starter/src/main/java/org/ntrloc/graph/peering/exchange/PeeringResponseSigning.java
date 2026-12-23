/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import java.io.IOException;
import java.security.PrivateKey;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

// Signs every answer this domain gives a peer (RequestSigning.signResponse), whatever it is -- an error included -- with
// this domain's own key for the relationship the request names: the target's key for what a source asks of its target
// (requests, status, changes, deliveries), the source's key for what a target asks of its source (lookups, searches,
// binaries). The whole answer is held until it's complete, so its signature covers every byte of it.
//
// An answer about no relationship this domain knows (an unknown id) can't be signed, and goes unsigned: the asker
// refuses it, as it would any unverifiable answer. A request for a relationship names none yet: the controller says
// which one it created (RESPONDING_FOR), and the answer is signed with that one's new target key.
class PeeringResponseSigning extends OncePerRequestFilter {

    static final String RESPONDING_FOR = PeeringResponseSigning.class.getName() + ".relationship";

    // What the source asks of its target; everything else under /peering/v1 the target asks of its source.
    private static final Set<String> ANSWERED_AS_TARGET = Set.of("requests", "status", "changes", "deliveries", "content-needed", "contents");

    private final PeeringRelationshipService store;

    PeeringResponseSigning(PeeringRelationshipService store) {
        this.store = store;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ContentCachingResponseWrapper held = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(request, held);
        } finally {
            String requestSignature = request.getHeader(RequestSigning.SIGNATURE_HEADER);
            String endpoint = request.getRequestURI().substring(request.getRequestURI().lastIndexOf('/') + 1);
            Object created = request.getAttribute(RESPONDING_FOR);
            String relationship = created != null ? created.toString() : request.getHeader(RequestSigning.RELATIONSHIP_HEADER);
            if (requestSignature != null) {
                keyFor(endpoint, relationship).ifPresent(key -> {
                    Instant now = Instant.now();
                    held.setHeader(RequestSigning.TIMESTAMP_HEADER, Long.toString(now.toEpochMilli()));
                    held.setHeader(RequestSigning.SIGNATURE_HEADER,
                            RequestSigning.signResponse(key, requestSignature, now, held.getStatus(), held.getContentAsByteArray()));
                });
            }
            held.copyBodyToResponse();
        }
    }

    private Optional<PrivateKey> keyFor(String endpoint, String relationship) {
        UUID id;
        try {
            id = UUID.fromString(relationship);
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
        Optional<String> key = ANSWERED_AS_TARGET.contains(endpoint)
                ? store.inbound(id).map(store::targetPrivateKey)
                : store.outbound(id).map(store::privateKey);
        return key.map(RequestSigning::decodePrivateKey);
    }
}
