/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.runtime.mcp.McpPrincipalResolverAdapter;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

/** The MCP tool for reading the schema. */
@Component
public class SchemaTools {

    private final SchemaService schemaService;
    private final McpPrincipalResolverAdapter principalResolver;

    /**
     * Creates the tools.
     *
     * @param schemaService reads the schema
     * @param principalResolver who is calling
     */
    public SchemaTools(SchemaService schemaService, McpPrincipalResolverAdapter principalResolver) {
        this.schemaService = schemaService;
        this.principalResolver = principalResolver;
    }

    /**
     * The full schema.
     *
     * @param requestContext the MCP request
     * @return the schema
     */
    @McpTool(description = """
            Retrieves the full graph schema: item types, traits, and link types, and every
            property each one defines (name, description, type, cardinality, usage).

            Each item type/trait lists the links it can participate in; each link entry
            identifies its target item type(s) and its own properties.

            Consult this before constructing a projection or mutation request -- item type
            names, property names, and link names must exactly match what's returned here.
            """)
    public AdminSchemaView getSchema(McpSyncRequestContext requestContext) {
        // The full schema, for any resolved caller: an agent needs all of it to build valid requests.
        principalResolver.requirePrincipal(requestContext);
        return schemaService.getAdminSchema();
    }
}
