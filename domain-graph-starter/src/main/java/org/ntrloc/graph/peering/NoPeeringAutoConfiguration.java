package org.ntrloc.graph.peering;

import org.ntrloc.graph.peering.exchange.inbound.journal.JournalEntry;
import org.ntrloc.graph.peering.exchange.inbound.journal.JournalStoreReader;
import org.ntrloc.graph.peering.exchange.inbound.journal.JournalStoreWriter;
import org.ntrloc.graph.peering.exchange.inbound.PeeringOriginWriter;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * What a domain has when no peering implementation is installed: nothing is foreign, and nothing foreign can be
 * recorded. Where foreign things came from (origins) and what was received about them (the journal) are the peering
 * implementation's to store; the rest of the starter only reads and writes them through PeeringOrigins,
 * PeeringOriginWriter, JournalStoreReader and JournalStoreWriter. An implementation provides those as beans, from an
 * auto-configuration ordered before this one, and these give way.
 */
@AutoConfiguration
public class NoPeeringAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(PeeringOrigins.class)
    NoPeeringOrigins noPeeringOrigins() {
        return new NoPeeringOrigins();
    }

    @Bean
    @ConditionalOnMissingBean(JournalStoreReader.class)
    NoJournal noJournal() {
        return new NoJournal();
    }

    /** Nothing is foreign: every type and item is local. */
    static final class NoPeeringOrigins implements PeeringOrigins, PeeringOriginWriter {

        @Override
        public Optional<ForeignOrigin> typeOrigin(UUID itemTypeId) {
            return Optional.empty();
        }

        @Override
        public Optional<UUID> localTypeId(ForeignOrigin origin) {
            return Optional.empty();
        }

        @Override
        public Optional<LentKind> kind(UUID itemTypeId) {
            return Optional.empty();
        }

        @Override
        public Optional<ForeignOrigin> itemOrigin(UUID itemId) {
            return Optional.empty();
        }

        @Override
        public Map<UUID, ForeignOrigin> itemOrigins(Collection<UUID> itemIds) {
            return Map.of();
        }

        @Override
        public Optional<UUID> localItemId(ForeignOrigin origin) {
            return Optional.empty();
        }

        @Override
        public List<UUID> proxiesFrom(String source) {
            return List.of();
        }

        @Override
        public List<UUID> lentTypesFrom(String source) {
            return List.of();
        }

        @Override
        public void recordTypeOrigin(UUID itemTypeId, ForeignOrigin origin, LentKind kind) {
            throw notInstalled();
        }

        @Override
        public void setTypeKind(UUID itemTypeId, LentKind kind) {
            throw notInstalled();
        }

        @Override
        public void remapTypeOrigin(ForeignOrigin origin, UUID itemTypeId, LentKind kind) {
            throw notInstalled();
        }

        @Override
        public void recordTraitOrigin(UUID traitId, ForeignOrigin origin) {
            throw notInstalled();
        }

        @Override
        public void remapTraitOrigin(ForeignOrigin origin, UUID traitId) {
            throw notInstalled();
        }

        @Override
        public void recordLinkOrigin(UUID linkId, ForeignOrigin origin) {
            throw notInstalled();
        }

        @Override
        public void forgetLinkOrigin(UUID linkId) {
            // nothing was received, so there's nothing to forget
        }

        @Override
        public void recordPropertyOrigin(UUID propertyId, ForeignOrigin origin) {
            throw notInstalled();
        }

        @Override
        public void recordItemOrigin(UUID itemId, ForeignOrigin origin) {
            throw notInstalled();
        }

        @Override
        public void forgetItemOrigin(UUID itemId) {
            // nothing is a proxy, so there's nothing to forget
        }
    }

    /** Nothing has been received, and nothing can be. */
    public static final class NoJournal implements JournalStoreReader, JournalStoreWriter {

        @Override
        public List<JournalEntry> readOriginStream(ForeignOrigin origin) {
            return List.of();
        }

        @Override
        public void append(JournalEntry entry, UUID itemId, UUID receivedBy, OffsetDateTime receivedDate) {
            throw notInstalled();
        }

        @Override
        public void purge(ForeignOrigin origin) {
            // nothing was received
        }
    }

    private static IllegalStateException notInstalled() {
        return new IllegalStateException("No peering implementation is installed: nothing foreign can be recorded");
    }
}
