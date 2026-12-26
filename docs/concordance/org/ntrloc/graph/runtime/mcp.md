# org.ntrloc.graph.runtime.mcp

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## McpPrincipalResolverAdapter

### `McpPrincipalResolverAdapter`

Shared by all four MCP tool classes (ProjectionTools, MutationTools, SchemaTools,
ProcessTools) -- see docs/ntrloc-principal-enforcement-plan.md, Part D, for why this used to
be copy-pasted across the first two and why that stopped being acceptable once a third and
fourth tool needed the exact same logic: there is no Spring mechanism that hands an MCP tool
method its caller's identity automatically the way a servlet filter chain does for a controller
(method security guards a resolved principal, it doesn't produce one), so every tool has to
resolve it this same manual way -- the Authorization header McpTransportContextConfig captured
off the underlying HTTP request, re-resolved via ExternalPrincipalResolver.byToken -- and
every tool must reject an unresolvable one the same way. There is no legitimate anonymous MCP
call (Part C): requirePrincipal is the one method every @McpTool method on every one of the
four tool classes calls first, even the two (SchemaTools, ProcessTools) whose own responses
aren't filtered by identity today -- rejecting an unauthenticated caller is a floor, not
conditional on whether this particular tool's output happens to be scoped by who's asking.

## McpSseTransportContextConfig

### `McpSseTransportContextConfig`

Overrides McpServerSseWebMvcAutoConfiguration's own transport-provider bean -- see
McpStreamableTransportContextConfig's own comment for why this needs to be a separate class
from that one (condition-phase mismatch if combined) and McpTransportContextConfig for the
shared extraction logic. SSE, not Streamable, is what's actually active by default in this app
today: confirmed by reading EnabledSseServerCondition/EnabledStreamableServerCondition
directly -- SSE's own protocol check is matchIfMissing=true, Streamable's is
matchIfMissing=false, and the application.yml never sets spring.ai.mcp.server.protocol.
(McpServerSseWebMvcAutoConfiguration is itself @Deprecated(forRemoval=true) upstream, same as
its WebFlux predecessor was, but still the one actually wired up until that default changes or
the app opts into STREAMABLE explicitly -- this class needs to keep working for whichever one
actually is active.)

Also defines the router-function bean the original autoconfiguration would otherwise have
provided -- same reasoning as the WebFlux version of this class had: its own
@ConditionalOnMissingBean(McpServerTransportProvider.class) sits at the *class* level, so once
this class's own transport-provider bean exists, Spring skips that original class *entirely*,
including the router-function bean that actually mounts /sse and /mcp/message. Streamable's own
autoconfiguration doesn't have this problem (no class-level @ConditionalOnMissingBean there,
only on its own transport-provider bean method), so McpStreamableTransportContextConfig doesn't
need the equivalent.

One API difference from the WebFlux builder, confirmed by decompiling both: this builder's
base-path setter is named baseUrl(String), not basePath(String) -- the field underneath is
named baseUrl on both, but only the WebFlux builder exposes it as basePath().

## McpStreamableTransportContextConfig

### `McpStreamableTransportContextConfig`

Overrides McpServerStreamableHttpWebMvcAutoConfiguration's own transport-provider bean (that
one is @ConditionalOnMissingBean, exactly for this kind of extension) purely to add a
contextExtractor -- see McpTransportContextConfig's own comment for why, and
MutationTools.executeMutation for where it actually gets used.

A whole separate @Configuration class per transport (this one, and
McpSseTransportContextConfig), not two @Bean methods on one shared class: each condition class
here (McpServerStdioDisabledCondition, EnabledStreamableServerCondition) extends
AllNestedConditions(ConfigurationPhase.PARSE_CONFIGURATION) -- confirmed by reading both
directly -- which Spring only evaluates correctly as a *class-level* @Conditional (that's the
phase at which a whole @Configuration class is decided as a parse candidate). Applying the same
annotation at the @Bean *method* level instead runs it in the wrong phase and doesn't reliably
exclude the other transport -- tried it, watched both this bean and the SSE one get created
simultaneously in the exact same context, `NoUniqueBeanDefinitionException` for
McpServerTransportProviderBase downstream. Splitting into separate classes, each conditional at
the class level exactly like Spring AI's own two autoconfiguration classes, is what SSE's own
belt-and-suspenders @ConditionalOnMissingBean(McpServerTransportProvider.class) additionally
checks against (see McpSseTransportContextConfig) -- but getting the phase right here is what
actually makes that check see the right thing.

One API difference from the WebFlux builder, confirmed by decompiling both: this builder's
endpoint setter is named mcpEndpoint(String), not messageEndpoint(String) -- same underlying
field name (mcpEndpoint) on both, but only the WebFlux builder exposes it as messageEndpoint().
