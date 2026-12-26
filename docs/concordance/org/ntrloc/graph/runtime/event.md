# org.ntrloc.graph.runtime.event

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## ClusterEventBroadcaster

### `ClusterEventBroadcaster#HEARTBEAT_INTERVAL`

Comfortably under the common ~60s default idle-connection timeout used by most reverse
proxies/load balancers/Kubernetes Ingress controllers -- an SSE comment line (ignored by
EventSource's message/named-event handling, so it never reaches application listeners) is
enough to keep those from treating this connection as idle and killing it. One shared timer
for every connected client, not one per connection (ClusterEventController used to merge a
fresh Flux.interval(...) into each individual subscriber's own stream) -- this broadcaster is
a singleton, so one scheduled task reaching every current registration is strictly less
overhead for the same effect.

## ClusterEventController

### `ClusterEventController`

The UIs' one SSE stream of ClusterEventBroadcaster's change signals. Each client asks for the
event types it wants (?types=), filtered here per connection before anything is written.

No explicit security config: falls under SecurityConfig's default .anyRequest().authenticated()
same as every other endpoint not under /admin/** or the open paths.

The heartbeat used to be built here, merged per-connection into each subscriber's own Flux --
it's now ClusterEventBroadcaster's concern instead (one shared scheduled task for every current
connection, see that class's own comment), since filtering is the only thing actually specific
to a given connection.

## ClusterEventVisibility

### `ClusterEventVisibility`

Implemented by any component that needs to restrict a specific event *type* to a subset of
principals -- e.g. a future DAM chat extension restricting chatMessage events to conversation
participants. Not needed for today's only event types (schemaChanged, taskChanged), which are
visible to every authenticated user -- ClusterEventVisibilityRegistry treats "no registered
predicate for this type" as "visible to everyone", so those need no implementation at all.
An ordinary Spring bean, discovered like any other -- see ClusterEventVisibilityRegistry for how
this is meant to be picked up automatically, including from a use-case-specific module's own
package, not just this one.

## ClusterEventVisibilityRegistry

### `ClusterEventVisibilityRegistry`

Aggregates every ClusterEventVisibility bean on the classpath -- core and any use-case-specific
module alike, via ordinary Spring dependency injection, no registration mechanism of our own
needed. A type with no registered predicate is visible to everyone (today's behavior for every
existing event type, none of which need scoping); a type with one or more predicates must
satisfy all of them.

## SseEmitterRegistry

### `SseEmitterRegistry`

Fanout to every connected SSE client (ClusterEventBroadcaster's): the owner says how an event
becomes an SSE payload; the registry only knows about delivery and cleanup, never event shape.

Direct delivery, not a buffered queue: a slow/dead client must never grow an unbounded backlog
for everyone else, matching the directBestEffort() semantics the old Sinks.Many-based
broadcasters used deliberately (see either class's own comment on why onBackpressureBuffer()
silently killed the whole stream under sustained volume with no draining subscriber). A
registration that fails to send is torn down immediately, not retried.

### `SseEmitterRegistry#completeAll()`

Ends every open stream. Each owning broadcaster calls this on ContextClosedEvent, which Spring
publishes before graceful shutdown starts waiting for in-flight requests: these streams have
no timeout and a closed browser never tells the server, so otherwise every shutdown with an
admin UI open waits out the full graceful-shutdown timeout (30s) for them. A client's
EventSource sees the stream end and reconnects on its own.
