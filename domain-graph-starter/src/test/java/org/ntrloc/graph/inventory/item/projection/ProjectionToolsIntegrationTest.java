/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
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

/** The projection MCP tool, end to end through the real beans; only the MCP request context is mocked. */
class ProjectionToolsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ProjectionTools projectionTools;

    @Autowired
    private PersonalAccessTokenService tokenService;

    @Autowired
    private UserStore userStore;

    @Test
    void projectItems_withNoAuthorizationHeader_isRejected() {
        McpSyncRequestContext requestContext = mock(McpSyncRequestContext.class);
        when(requestContext.transportContext()).thenReturn(McpTransportContext.EMPTY);

        assertThatThrownBy(() -> projectionTools.projectItems(
                new CollectionProjectionSpec("CoordinatorTestProduct", null, null), requestContext))
                .isInstanceOf(ResponseStatusException.class);
    }

    /** An authenticated call gets through ItemReadService's own guard. */
    @Test
    void projectItems_withAValidBearerToken_succeeds() {
        var user = userStore.createUser("MCP Projection Test User", "mcp-projection-user-" + UUID.randomUUID() + "@example.com", true);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        var issued = tokenService.issue(principal, "projection-test-token", null);

        McpSyncRequestContext requestContext = mock(McpSyncRequestContext.class);
        when(requestContext.transportContext())
                .thenReturn(McpTransportContext.create(Map.of("authorization", "Bearer " + issued.rawToken())));

        var result = projectionTools.projectItems(
                new CollectionProjectionSpec("CoordinatorTestProduct", null, null), requestContext);

        assertThat(result).isNotNull();
    }
}
