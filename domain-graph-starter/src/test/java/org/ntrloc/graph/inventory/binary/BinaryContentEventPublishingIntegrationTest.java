/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.PayloadApplicationEvent;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.graph.inventory.binary.TestBinaries.SEEDED;

/**
 * Content events at the moment they're published: Created once for new content, never for a duplicate. The listener is
 * added to the running context rather than declared as a bean, so this test shares the cached context: another context
 * would run a second job executor against the same database.
 */
class BinaryContentEventPublishingIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private BinaryStore binaryStore;

    @Autowired
    private BinaryWriteService binaryWrite;

    @Autowired
    private ConfigurableApplicationContext applicationContext;

    @Test
    void store_forNewContent_publishesBinaryContentEventCreatedExactlyOnce() throws Exception {
        List<BinaryContentEvent.Created> events = recordCreatedEvents();
        byte[] content = ("event publish test " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);

        binaryWrite.store(SEEDED, new ByteArrayInputStream(content));

        assertThat(events).hasSize(1);
    }

    @Test
    void store_forIdenticalContentTwice_publishesCreatedOnce_thenReusedWhileItHasNoExtractedMetadata() throws Exception {
        List<BinaryContentEvent> events = recordEvents();
        byte[] content = ("dedup event publish test " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);

        UUID id = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));
        binaryWrite.store(SEEDED, new ByteArrayInputStream(content));

        assertThat(events).containsExactly(new BinaryContentEvent.Created(id), new BinaryContentEvent.Reused(id));
    }

    @Test
    void store_forIdenticalContent_publishesNothingOnceItsMetadataIsExtracted() throws Exception {
        byte[] content = ("extracted dedup test " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
        UUID id = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));
        binaryStore.updateMetadata(id, Map.of(), Map.of("format", "TEST"), Map.of());
        List<BinaryContentEvent> events = recordEvents();

        assertThat(binaryWrite.store(SEEDED, new ByteArrayInputStream(content))).isEqualTo(id);

        assertThat(events).isEmpty();
    }

    /**
     * A fresh listener/list per test, scoped to only that test's own store() calls -- not a shared field -- so there's
     * no baseline to subtract and no risk of one test's events leaking into another's count.
     */
    private List<BinaryContentEvent.Created> recordCreatedEvents() {
        List<BinaryContentEvent.Created> created = new CopyOnWriteArrayList<>();
        applicationContext.addApplicationListener(new ApplicationListener<ApplicationEvent>() {
            @Override
            public void onApplicationEvent(ApplicationEvent event) {
                if (event instanceof PayloadApplicationEvent<?> payloadEvent
                        && payloadEvent.getPayload() instanceof BinaryContentEvent.Created c) {
                    created.add(c);
                }
            }
        });
        return created;
    }

    private List<BinaryContentEvent> recordEvents() {
        List<BinaryContentEvent> events = new CopyOnWriteArrayList<>();
        applicationContext.addApplicationListener(new ApplicationListener<ApplicationEvent>() {
            @Override
            public void onApplicationEvent(ApplicationEvent event) {
                if (event instanceof PayloadApplicationEvent<?> payloadEvent
                        && payloadEvent.getPayload() instanceof BinaryContentEvent e) {
                    events.add(e);
                }
            }
        });
        return events;
    }
}
