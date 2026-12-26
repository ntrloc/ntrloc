# org.ntrloc.graph.runtime.cluster

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## ForwardedHeadersEnvironmentPostProcessor

### `ForwardedHeadersEnvironmentPostProcessor`

ntrloc normally runs behind a load balancer that terminates TLS (an AWS ALB, ingress-nginx, ...),
and builds absolute URLs from each request: OIDC redirect URIs, SAML entity IDs and endpoints,
whether the session cookie is Secure. Those must describe the public address the browser used,
which only the balancer's X-Forwarded-* headers carry. "native" is Tomcat's RemoteIpValve, which
honors them only from private and loopback addresses -- where a balancer connects from -- so a
client reaching a node directly can't spoof them.

addLast: a default, so a deployment can still choose its own strategy.
