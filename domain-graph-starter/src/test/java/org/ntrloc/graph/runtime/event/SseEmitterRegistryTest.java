/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.event;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SseEmitterRegistryTest {

    private final SseEmitterRegistry<String> registry = new SseEmitterRegistry<>(type -> SseEmitter.event().data(type));

    // completeAll() is what lets the application shut down without waiting out graceful shutdown's timeout for SSE
    // streams no client will ever close (see its own comment).
    @Test
    void completeAll_completesEveryOpenStream() {
        SseEmitter first = registry.register();
        SseEmitter second = registry.register();

        registry.completeAll();

        assertThatThrownBy(() -> first.send("after shutdown")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> second.send("after shutdown")).isInstanceOf(IllegalStateException.class);
    }

    // A browser that went away fails the send, and the container, having already ended its connection, refuses to end
    // it again. The event still reaches every other connection, and the dead one is dropped.
    @Test
    void aConnectionThatAlreadyEnded_doesntStopTheEventReachingTheOthers() {
        Deque<SseEmitter> next = new ArrayDeque<>();
        Emitter dead = new Emitter();
        Emitter live = new Emitter();
        next.add(dead);
        next.add(live);
        SseEmitterRegistry<String> registry = new SseEmitterRegistry<>(type -> SseEmitter.event().data(type), next::poll);
        registry.register();
        registry.register();
        dead.gone = true;

        int delivered = registry.publish("schemaChanged");

        assertThat(delivered).isEqualTo(1);
        assertThat(live.sent).isEqualTo(2);
        assertThat(registry.size()).isEqualTo(1);
    }

    /**
     * Counts what it's sent; once gone, fails a send as a closed socket does and refuses to be ended, as Tomcat does
     * after its own error handling has run.
     */
    private static final class Emitter extends SseEmitter {
        boolean gone;
        int sent;

        @Override
        public void send(SseEventBuilder event) throws IOException {
            if (gone) throw new IOException("Broken pipe");
            sent++;
        }

        @Override
        public void completeWithError(Throwable ex) {
            throw new IllegalStateException("The AsyncContext was already ended");
        }
    }
}
