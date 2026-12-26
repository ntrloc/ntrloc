/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.mcp;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Resolves an MCP tool call's caller from the Authorization header of the request it came in on. Every tool method
 * calls requirePrincipal first: there's no anonymous MCP call.
 */
@Component
public class McpPrincipalResolverAdapter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final ExternalPrincipalResolver principals;

    /**
     * Creates the adapter.
     *
     * @param principals resolves principals from requests
     */
    public McpPrincipalResolverAdapter(ExternalPrincipalResolver principals) {
        this.principals = principals;
    }

    /**
     * The principal behind an MCP call.
     *
     * @param requestContext the MCP request
     * @return the principal
     * @throws ResponseStatusException 401 when no principal can be resolved
     */
    public NtrlocPrincipal requirePrincipal(McpSyncRequestContext requestContext) {
        NtrlocPrincipal principal = resolvePrincipal(requestContext);
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unable to resolve an authenticated principal for this MCP call");
        }
        return principal;
    }

    // byToken is a blocking JDBC call, safe here since Spring AI invokes a
    // "Sync" @McpTool method's body off the event loop, unlike the transport-context extraction
    // itself (see McpTransportContextConfig's own comment on why the raw header, not a resolved
    // principal, is what gets captured there).
    private NtrlocPrincipal resolvePrincipal(McpSyncRequestContext requestContext) {
        Object header = requestContext.transportContext().get(McpTransportContextConfig.AUTHORIZATION_TRANSPORT_KEY);
        if (!(header instanceof String authorization) || !authorization.startsWith(BEARER_PREFIX)) {
            return null;
        }
        String rawToken = authorization.substring(BEARER_PREFIX.length());
        return principals.byToken(rawToken).orElse(null);
    }
}
