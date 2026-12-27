/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.mcp;

import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpServerTransportProvider;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerStdioDisabledCondition;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerSseProperties;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcSseServerTransportProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import tools.jackson.databind.json.JsonMapper;

/**
 * The SSE transport (active unless spring.ai.mcp.server.protocol says otherwise), replacing the autoconfiguration's to
 * capture each request's headers. Also defines the router the replaced autoconfiguration would have, since it's skipped
 * entirely.
 */
@Configuration
@ConditionalOnClass(WebMvcSseServerTransportProvider.class)
@ConditionalOnMissingBean(McpServerTransportProvider.class)
@EnableConfigurationProperties(McpServerSseProperties.class)
@Conditional({ McpServerStdioDisabledCondition.class, McpServerAutoConfiguration.EnabledSseServerCondition.class })
public class McpSseTransportContextConfig {

    /** Creates the configuration. */
    public McpSseTransportContextConfig() {
        // Constructor required by doclint for Javadoc purposes.
    }

    /**
     * The SSE transport, capturing each request's headers.
     *
     * @param jsonMapper the MCP server's JSON mapper
     * @param serverProperties the SSE endpoint's settings
     * @return the transport
     */
    @Bean
    @ConditionalOnMissingBean
    public WebMvcSseServerTransportProvider webMvcTransport(
            @Qualifier("mcpServerJsonMapper") JsonMapper jsonMapper,
            McpServerSseProperties serverProperties) {
        return WebMvcSseServerTransportProvider.builder()
                .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
                .baseUrl(serverProperties.getBaseUrl())
                .messageEndpoint(serverProperties.getSseMessageEndpoint())
                .sseEndpoint(serverProperties.getSseEndpoint())
                .keepAliveInterval(serverProperties.getKeepAliveInterval())
                .contextExtractor(McpTransportContextConfig::extractAuthorizationHeader)
                .build();
    }

    /**
     * The router for the SSE transport's endpoints.
     *
     * @param webMvcProvider the transport
     * @return the router
     */
    @Bean
    @ConditionalOnMissingBean(name = "webMvcSseServerRouterFunction")
    public RouterFunction<?> webMvcSseServerRouterFunction(WebMvcSseServerTransportProvider webMvcProvider) {
        return webMvcProvider.getRouterFunction();
    }
}
