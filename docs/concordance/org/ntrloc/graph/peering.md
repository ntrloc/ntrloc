# org.ntrloc.graph.peering

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

The package as a whole: domain-peering-design-summary.md (ntrloc-experimental), section 11.

Section numbers: §2, §7 and §11.x are in domain-peering-design-summary.md, §9.x in materialized-proxies-design.md
(both in ntrloc-experimental), and §3.x in docs/ntrloc-operational-problems-design.md.

## ForeignOrigin

### `ForeignOrigin`

References: docs/domain-peering-design-summary.md

## LentKind

### `LentKind`

References: §11.12

## PeeringOrigins

### `PeeringOrigins#kind(UUID)`

References: §11.12

### `PeeringOrigins#traitOrigin(UUID)`

References: materialized-proxies-design §9.7

### `PeeringOrigins#propertyOrigin(UUID)`

References: materialized-proxies-design §9.8

### `PeeringOrigins#linkOrigin(UUID)`

References: materialized-proxies-design §9.9

## ProxyResolver

### `ProxyResolver`

References: §7

### `ProxyResolver#resolve(String, Set, Set)`

References: §11.12

### `ProxyResolver#reach(String, Set, Set)`

References: §11.12

### `ProxyResolver#search(String, UUID, CollectionProjectionSpec, boolean)`

References: §11.12
