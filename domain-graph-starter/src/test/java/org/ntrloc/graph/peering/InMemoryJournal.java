package org.ntrloc.graph.peering;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.ntrloc.graph.db.partition.journal.JournalEntry;
import org.ntrloc.graph.db.partition.journal.JournalStoreReader;
import org.ntrloc.graph.db.partition.journal.JournalStoreWriter;
import org.springframework.stereotype.Component;

/**
 * The starter's tests' journal: in memory, standing in for a peering implementation's (org.ntrloc.peering stores it for
 * real, and tests that storage itself). Writes are undone if their transaction rolls back.
 */
@Component
public class InMemoryJournal implements JournalStoreReader, JournalStoreWriter {

    private final Map<ForeignOrigin, List<JournalEntry>> streams = new ConcurrentHashMap<>();

    @Override
    public synchronized List<JournalEntry> readOriginStream(ForeignOrigin origin) {
        return List.copyOf(streams.getOrDefault(origin, List.of()));
    }

    @Override
    public synchronized void append(JournalEntry entry, UUID itemId, UUID receivedBy, OffsetDateTime receivedDate) {
        List<JournalEntry> stream = streams.computeIfAbsent(entry.origin(), _ -> new ArrayList<>());
        stream.add(entry);
        Rollbacks.onRollback(() -> {
            synchronized (this) {
                stream.remove(entry);
            }
        });
    }

    @Override
    public synchronized void purge(ForeignOrigin origin) {
        List<JournalEntry> before = streams.remove(origin);
        if (before != null) Rollbacks.onRollback(() -> {
            synchronized (this) {
                streams.put(origin, before);
            }
        });
    }
}
