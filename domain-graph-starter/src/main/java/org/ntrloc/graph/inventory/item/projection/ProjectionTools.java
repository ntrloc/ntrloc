/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectionResult;
import org.ntrloc.graph.runtime.mcp.McpPrincipalResolverAdapter;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** The MCP tool for collection projections. */
@Component
public class ProjectionTools {

    private static final Logger LOG = LoggerFactory.getLogger(ProjectionTools.class);

    private final ItemReadService itemReadService;
    private final McpPrincipalResolverAdapter principalResolver;

    /**
     * Creates the tools.
     *
     * @param itemReadService reads items
     * @param principalResolver who is calling
     */
    public ProjectionTools(ItemReadService itemReadService, McpPrincipalResolverAdapter principalResolver) {
        this.itemReadService = itemReadService;
        this.principalResolver = principalResolver;
    }

    /**
     * Runs a collection projection.
     *
     * @param spec the projection
     * @param requestContext the MCP request
     * @return the page of items
     */
    @McpTool(description = """
            Retrieves items of a given type using a projection, with optional sorting/filtering.

            This is a read-only operation.

            Consult the schema (getSchema) first: itemTypeName must exactly match an item type
            name from the schema, and any sorted or filtered property must be one of that
            item type's own properties. Sort is a list of keys, first first: {"type": "PROPERTY",
            "property": ..., "direction": "ASC"|"DESC"}, {"type": "SYSTEM", "field": one of itemId,
            itemType, createdDate, createdBy, updatedDate, updatedBy, visibilityState}, or
            {"type": "AGGREGATE", "aggregate": a name defined in aggregates, e.g. {"contributorCount":
            {"type": "LINK_COUNT", "link": "contributors"}}}.

            A property nested inside a property group is addressed by dot-separated path
            (e.g. "dimensions.widthCm"), one segment per level of nesting -- this applies to a
            predicate's propertyName, a PROPERTY sort, and facet field alike. A trait's properties are
            addressed under the trait's name (e.g. "File.mimeType"). The path must end on a
            leaf (scalar) property; naming a group itself, without a leaf beneath it,
            is not a valid filter/sort/facet target.

            Results are paginated: at most 50 items are returned per call unless a larger limit is
            requested (capped at 500 regardless), and totalCount in the response is the count of
            all matching items, not just the ones returned -- use offset to page through the rest.
            """)
    public ProjectionResult projectItems(@ToolParam(description = """
            The collection projection specification: item type name, optional sort keys and
            aggregates, optional filter/facets, optional offset/limit (default limit 50, max 500).
            """) CollectionProjectionSpec spec, McpSyncRequestContext requestContext) {
        try {
            NtrlocPrincipal principal = principalResolver.requirePrincipal(requestContext);
            LOG.info("Projecting items with spec {} as {}", spec, principal.email());
            ProjectionResult result = itemReadService.project(spec, "", principal);
            LOG.info("Projected {} item(s)", result.items().size());
            return result;
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            LOG.error("Error while projecting items", e);
            throw new RuntimeException("Error while projecting items", e);
        }
    }
}
