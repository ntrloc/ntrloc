package org.ntrloc.peering;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.ntrloc.graph.db.partition.journal.JournalEntry;
import org.ntrloc.graph.db.partition.journal.JournalStoreReader;
import org.ntrloc.graph.db.partition.journal.JournalStoreWriter;
import org.ntrloc.graph.db.partition.journal.BinaryLinkReceived;
import org.ntrloc.graph.db.partition.journal.BinaryLinkRemoved;
import org.ntrloc.graph.db.partition.journal.LinkReceived;
import org.ntrloc.graph.db.partition.journal.LinkRemoved;
import org.ntrloc.graph.db.partition.journal.ProxyReceived;
import org.ntrloc.graph.db.partition.journal.ProxyReclaimed;
import org.ntrloc.graph.db.partition.journal.ProxyReleased;
import org.ntrloc.graph.db.partition.journal.ProxyUpdated;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.ObjectMapper;

// journal_entry (V1_0_0_1__baseline.sql): what's been received about proxies, for the starter, which reads and
// writes it through JournalStoreReader and JournalStoreWriter -- written only by its JournalRegisterCoordinatorImpl.
class PeeringJournalStore implements JournalStoreReader, JournalStoreWriter {

    private static final String PARAM_SOURCE = "source";
    private static final String PARAM_ORIGIN_ITEM_ID = "originItemId";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    PeeringJournalStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public void append(JournalEntry entry, UUID itemId, UUID receivedBy, OffsetDateTime receivedDate) {
        jdbcClient.sql("""
                INSERT INTO journal_entry (source, origin_item_id, item_id, entry_type, payload, received_date, received_by)
                VALUES (:source, :originItemId, :itemId, :entryType, :payload::jsonb, :receivedDate, :receivedBy)
                """)
                .param(PARAM_SOURCE, entry.origin().source())
                .param(PARAM_ORIGIN_ITEM_ID, entry.origin().id())
                .param("itemId", itemId)
                .param("entryType", entryTypeOf(entry))
                .param("payload", objectMapper.writeValueAsString(entry))
                .param("receivedDate", receivedDate)
                .param("receivedBy", receivedBy)
                .update();
    }

    @Override
    public void purge(ForeignOrigin origin) {
        jdbcClient.sql("DELETE FROM journal_entry WHERE source = :source AND origin_item_id = :originItemId")
                .param(PARAM_SOURCE, origin.source())
                .param(PARAM_ORIGIN_ITEM_ID, origin.id())
                .update();
    }

    @Override
    public List<JournalEntry> readOriginStream(ForeignOrigin origin) {
        return jdbcClient.sql("""
                SELECT payload FROM journal_entry WHERE source = :source AND origin_item_id = :originItemId
                ORDER BY sequence_number
                """)
                .param(PARAM_SOURCE, origin.source())
                .param(PARAM_ORIGIN_ITEM_ID, origin.id())
                .query((rs, _) -> objectMapper.readValue(rs.getString("payload"), JournalEntry.class))
                .list();
    }

    private static String entryTypeOf(JournalEntry entry) {
        return switch (entry) {
            case ProxyReceived _ -> "PROXY_RECEIVED";
            case ProxyUpdated _ -> "PROXY_UPDATED";
            case ProxyReclaimed _ -> "PROXY_RECLAIMED";
            case ProxyReleased _ -> "PROXY_RELEASED";
            case LinkReceived _ -> "LINK_RECEIVED";
            case LinkRemoved _ -> "LINK_REMOVED";
            case BinaryLinkReceived _ -> "BINARY_LINK_RECEIVED";
            case BinaryLinkRemoved _ -> "BINARY_LINK_REMOVED";
        };
    }
}
