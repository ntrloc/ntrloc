/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicReference;

/**
 * The binary type registry, read-only: binary types, traits, known properties, and recognition. The registry changes
 * only when {@link BinaryTypeRegistrar} runs at startup, so the snapshot is kept until then, or until the database is
 * replaced.
 */
@Service
public class BinarySchemaService {

    private final BinarySchemaStoreReader store;
    private final AtomicReference<BinarySchema> current = new AtomicReference<>();

    BinarySchemaService(BinarySchemaStoreReader store) {
        this.store = store;
    }

    /**
     * The binary schema as registered.
     *
     * @return the schema
     */
    public BinarySchema schema() {
        BinarySchema schema = current.get();
        if (schema == null) {
            schema = store.load();
            current.compareAndSet(null, schema);
        }
        return schema;
    }

    void reload() {
        current.set(null);
    }

    @EventListener(DatabaseReplacedEvent.class)
    void onDatabaseReplaced() {
        reload();
    }
}
