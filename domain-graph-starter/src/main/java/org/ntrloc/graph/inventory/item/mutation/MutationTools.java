/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.runtime.mcp.McpPrincipalResolverAdapter;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.stream.Collectors;

/** The MCP tool for running mutation requests. */
@Component
public class MutationTools {

    private static final Logger LOG = LoggerFactory.getLogger(MutationTools.class);

    /**
     * Goes through ItemWriteService, not MutationRequestProcessor directly -- see MutationController's identical
     * comment; ItemWriteService is the one entry point for both reads and writes now.
     */
    private final ItemWriteService itemWriteService;
    private final McpPrincipalResolverAdapter principalResolver;

    /**
     * Creates the tools.
     *
     * @param itemWriteService writes items
     * @param principalResolver who is calling
     */
    public MutationTools(ItemWriteService itemWriteService, McpPrincipalResolverAdapter principalResolver) {
        this.itemWriteService = itemWriteService;
        this.principalResolver = principalResolver;
    }

    /**
     * Runs a mutation request.
     *
     * @param request the request
     * @param requestContext the MCP request
     * @return what it did
     */
    @McpTool(description = """
            Creates, updates, or deletes items and links in one atomic request.

            Consult the schema (getSchema) first: itemTypeName, property names, and link
            perspective names must exactly match what's returned there.

            Item creates: itemTypeName plus a properties map (name -> value). Supply a refId to
            reference the not-yet-persisted item from a link in the same request (see below).
            Item updates: itemId plus a properties map, which is a diff -- an absent key leaves
            that property unchanged, a null value clears it. Item deletes: itemId only.

            Link creates: firstItem/secondItem, each a perspective name plus an item reference,
            and an optional properties map. An item reference is either {"type":"EXISTING",
            "itemId":...} for an already-persisted item, or {"type":"NEW","refId":...} to point at
            an item being created earlier in this same request. There is no link type field --
            which link type applies is derived entirely from the two perspectives named. Link
            updates: linkId plus a properties diff. Link deletes: linkId only.

            Example: to create an item and link it to an existing item in one call, give the new
            item's create mutation a refId (e.g. "a"), then reference {"type":"NEW","refId":"a"}
            as one endpoint of the link create mutation.

            The whole request is validated before anything is written: if any item or link
            mutation is invalid, nothing is persisted and every validation error found is reported
            at once, not just the first.
            """)
    public MutationResponse executeMutation(@ToolParam(description = """
            The mutation request: a list of item mutations and a list of item link mutations, applied
            together as one atomic transaction.
            """) MutationRequest request, McpSyncRequestContext requestContext) {
        try {
            NtrlocPrincipal principal = principalResolver.requirePrincipal(requestContext);
            LOG.info("Executing mutation {} as {}", request, principal.email());
            MutationResponse response = itemWriteService.mutate(request, principal);
            LOG.info("Mutation applied: {} item(s), {} link(s)", response.items().size(), response.itemLinks().size());
            return response;
        } catch (ResponseStatusException e) {
            throw e;
        } catch (MutationValidationException e) {
            String detail = e.errors().stream()
                    .map(error -> error.path() + ": " + error.message())
                    .collect(Collectors.joining("; "));
            LOG.warn("Mutation request failed validation: {}", detail);
            throw e;
        } catch (Exception e) {
            LOG.error("Error while executing mutation", e);
            throw new RuntimeException("Error while executing mutation", e);
        }
    }
}
