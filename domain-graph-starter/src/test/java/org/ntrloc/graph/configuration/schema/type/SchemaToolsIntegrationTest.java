/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import io.modelcontextprotocol.common.McpTransportContext;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.PersonalAccessTokenService;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The schema MCP tool, end to end: an unauthenticated caller is refused, and any authenticated one gets the whole
 * schema.
 */
class SchemaToolsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SchemaTools schemaTools;

    @Autowired
    private PersonalAccessTokenService tokenService;

    @Autowired
    private UserStore userStore;

    @Test
    void getSchema_withNoAuthorizationHeader_isRejected() {
        McpSyncRequestContext requestContext = mock(McpSyncRequestContext.class);
        when(requestContext.transportContext()).thenReturn(McpTransportContext.EMPTY);

        assertThatThrownBy(() -> schemaTools.getSchema(requestContext))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void getSchema_withAValidBearerToken_succeeds() {
        var user = userStore.createUser("MCP Schema Test User", "mcp-schema-user-" + UUID.randomUUID() + "@example.com", true);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        var issued = tokenService.issue(principal, "schema-test-token", null);

        McpSyncRequestContext requestContext = mock(McpSyncRequestContext.class);
        when(requestContext.transportContext())
                .thenReturn(McpTransportContext.create(Map.of("authorization", "Bearer " + issued.rawToken())));

        var result = schemaTools.getSchema(requestContext);

        assertThat(result).isNotNull();
        assertThat(result.items()).isNotNull();
    }
}
