package org.ntrloc.graph.peering;

import org.ntrloc.graph.peering.exchange.inbound.journal.JournalStoreReader;
import org.ntrloc.graph.peering.exchange.inbound.journal.JournalStoreWriter;
import org.ntrloc.graph.peering.exchange.inbound.PeeringOriginWriter;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReclaimed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class NoPeeringAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(NoPeeringAutoConfiguration.class));

    @Test
    void withoutAPeeringImplementation_nothingIsForeign_andNothingForeignCanBeRecorded() {
        runner.run(context -> {
            PeeringOrigins origins = context.getBean(PeeringOrigins.class);
            ForeignOrigin origin = new ForeignOrigin("somewhere", UUID.randomUUID());
            assertThat(origins.isForeignType(UUID.randomUUID())).isFalse();
            assertThat(origins.isProxy(UUID.randomUUID())).isFalse();
            assertThat(origins.itemOrigins(List.of(UUID.randomUUID()))).isEmpty();
            assertThat(origins.proxiesFrom("somewhere")).isEmpty();
            assertThatThrownBy(() -> context.getBean(PeeringOriginWriter.class).recordItemOrigin(UUID.randomUUID(), origin))
                    .hasMessageContaining("No peering implementation");
            assertThat(context.getBean(JournalStoreReader.class).readOriginStream(origin)).isEmpty();
            assertThatThrownBy(() -> context.getBean(JournalStoreWriter.class)
                    .append(new ProxyReclaimed(origin), UUID.randomUUID(), UUID.randomUUID(), OffsetDateTime.now()))
                    .hasMessageContaining("No peering implementation");
        });
    }

    @Test
    void aPeeringImplementationsStoresReplaceTheDefaults() {
        runner.withBean(InMemoryPeeringOrigins.class, () -> new InMemoryPeeringOrigins(null))
                .withBean(InMemoryJournal.class)
                .run(context -> {
                    assertThat(context.getBean(PeeringOrigins.class)).isInstanceOf(InMemoryPeeringOrigins.class);
                    assertThat(context.getBean(PeeringOriginWriter.class)).isInstanceOf(InMemoryPeeringOrigins.class);
                    assertThat(context.getBean(JournalStoreReader.class)).isInstanceOf(InMemoryJournal.class);
                    assertThat(context.getBean(JournalStoreWriter.class)).isInstanceOf(InMemoryJournal.class);
                });
    }
}
