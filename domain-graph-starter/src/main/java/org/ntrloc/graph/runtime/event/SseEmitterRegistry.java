package org.ntrloc.graph.runtime.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Predicate;

// Shared fanout mechanism for ClusterEventBroadcaster/TaskEventBroadcaster/SchemaChangeBroadcaster,
// all three of which follow the identical shape: some upstream source (a Hazelcast topic listener,
// a direct publish() call) feeds every currently-connected SSE client the same event. Each
// broadcaster owns one instance of this, parameterized by how it turns its own event type into an
// SSE payload -- the registry itself only knows about delivery and cleanup, never event shape.
//
// Direct delivery, not a buffered queue: a slow/dead client must never grow an unbounded backlog
// for everyone else, matching the directBestEffort() semantics the old Sinks.Many-based
// broadcasters used deliberately (see either class's own comment on why onBackpressureBuffer()
// silently killed the whole stream under sustained volume with no draining subscriber). A
// registration that fails to send is torn down immediately, not retried.
public class SseEmitterRegistry<T> {

    private static final Logger LOG = LoggerFactory.getLogger(SseEmitterRegistry.class);

    private record Registration<T>(SseEmitter emitter, Predicate<T> filter) {}

    private final Function<T, SseEmitter.SseEventBuilder> toEvent;
    private final java.util.function.Supplier<SseEmitter> emitters;
    private final List<Registration<T>> registrations = new CopyOnWriteArrayList<>();

    // No timeout (0L): these streams are meant to stay open until the client disconnects, same as
    // the Flux-based versions they replace, which only ever completed on cancellation.
    public SseEmitterRegistry(Function<T, SseEmitter.SseEventBuilder> toEvent) {
        this(toEvent, () -> new SseEmitter(0L));
    }

    SseEmitterRegistry(Function<T, SseEmitter.SseEventBuilder> toEvent, java.util.function.Supplier<SseEmitter> emitters) {
        this.toEvent = toEvent;
        this.emitters = emitters;
    }

    public SseEmitter register() {
        return register(event -> true);
    }

    public SseEmitter register(Predicate<T> filter) {
        SseEmitter emitter = emitters.get();
        Registration<T> registration = new Registration<>(emitter, filter);
        registrations.add(registration);
        LOG.debug("SSE client connected ({} open)", registrations.size());
        emitter.onCompletion(() -> unregister(registration, "completed"));
        emitter.onTimeout(() -> unregister(registration, "timed out"));
        emitter.onError(e -> unregister(registration, "failed"));
        // Sent at once, so the response starts now: otherwise nothing reaches the client, not even the
        // headers that open its EventSource, until the first event or heartbeat (up to 30 seconds).
        send(registration, SseEmitter.event().comment("connected"));
        return emitter;
    }

    private void unregister(Registration<T> registration, String how) {
        if (registrations.remove(registration)) {
            LOG.debug("SSE client {} ({} open)", how, registrations.size());
        }
    }

    public int size() {
        return registrations.size();
    }

    // Returns how many clients it was sent to.
    public int publish(T event) {
        int delivered = 0;
        for (Registration<T> registration : registrations) {
            if (registration.filter().test(event) && send(registration, toEvent.apply(event))) {
                delivered++;
            }
        }
        return delivered;
    }

    // Ends every open stream. Each owning broadcaster calls this on ContextClosedEvent, which Spring
    // publishes before graceful shutdown starts waiting for in-flight requests: these streams have
    // no timeout and a closed browser never tells the server, so otherwise every shutdown with an
    // admin UI open waits out the full graceful-shutdown timeout (30s) for them. A client's
    // EventSource sees the stream end and reconnects on its own.
    public void completeAll() {
        List<Registration<T>> ending = List.copyOf(registrations);
        registrations.removeAll(ending);
        for (Registration<T> registration : ending) {
            try {
                registration.emitter().complete();
            } catch (RuntimeException e) {
                LOG.debug("An SSE connection had already ended", e);
            }
        }
    }

    // For a shared heartbeat: a comment line is ignored by EventSource's message/named-event
    // handling, so it never reaches application listeners, but it's enough to keep a reverse
    // proxy/load balancer from treating an otherwise-idle connection as dead.
    public void broadcastComment(String comment) {
        for (Registration<T> registration : registrations) {
            send(registration, SseEmitter.event().comment(comment));
        }
    }

    private boolean send(Registration<T> registration, SseEmitter.SseEventBuilder event) {
        try {
            registration.emitter().send(event);
            return true;
        } catch (IOException | IllegalStateException e) {
            LOG.debug("Dropping a dead SSE connection", e);
            registrations.remove(registration);
            // The container may have ended it already (its error handling ran first), and then refuses: either way
            // it's gone, and the other connections still get the event.
            try {
                registration.emitter().completeWithError(e);
            } catch (RuntimeException alreadyEnded) {
                LOG.debug("The dead SSE connection had already ended", alreadyEnded);
            }
            return false;
        }
    }
}
