/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import io.modelcontextprotocol.common.McpTransportContext;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.security.identity.user.PersonalAccessTokenService;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authorization.AuthorizationDeniedException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The mutation MCP tool, end to end, called as a real bean, as ProjectionToolsIntegrationTest does. */
class MutationToolsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationTools mutationTools;

    @Autowired
    private PersonalAccessTokenService tokenService;

    @Autowired
    private UserStore userStore;

    /** The tool refuses an unresolvable caller itself, with a 401, before ItemWriteService's own guard is reached. */
    @Test
    void executeMutation_withNoAuthorizationHeader_isRejected() {
        McpSyncRequestContext requestContext = mock(McpSyncRequestContext.class);
        when(requestContext.transportContext()).thenReturn(McpTransportContext.EMPTY);

        assertThatThrownBy(() -> mutationTools.executeMutation(
                new MutationRequest(List.of(), List.of()), requestContext))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .isNotInstanceOf(AuthorizationDeniedException.class);
    }

    // The property that matters here: a real, authenticated MCP call makes it all the way through
    // ItemWriteService.mutate's own @PreAuthorize guard (added in Part C) without being incorrectly
    // rejected -- proving the new guard doesn't break the one legitimate path into this tool.
    @Test
    void executeMutation_withAValidBearerToken_succeeds() {
        var user = userStore.createUser("MCP Mutation Test User", "mcp-mutation-user-" + UUID.randomUUID() + "@example.com", true);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        var issued = tokenService.issue(principal, "mutation-test-token", null);

        McpSyncRequestContext requestContext = mock(McpSyncRequestContext.class);
        when(requestContext.transportContext())
                .thenReturn(McpTransportContext.create(Map.of("authorization", "Bearer " + issued.rawToken())));

        var response = mutationTools.executeMutation(
                new MutationRequest(List.of(new ItemCreateMutation(null, "CoordinatorTestProduct", Map.of())), List.of()),
                requestContext);

        assertThat(response.items()).hasSize(1);
    }
}
