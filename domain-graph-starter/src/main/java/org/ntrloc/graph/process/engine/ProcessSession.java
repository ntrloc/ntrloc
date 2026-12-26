/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.common.engine.impl.interceptor.Session;
import org.flowable.common.engine.impl.persistence.entity.Entity;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Flowable's unit of work, in place of MyBatis's DbSqlSession: writes go straight through JdbcClient, in the ambient
 * transaction. It caches entities per command, since the engine mutates them in place and expects the same object from
 * each lookup, and writes back at flush whatever was changed without a further update().
 */
public class ProcessSession implements Session {

    private final JdbcClient jdbcClient;
    private final Map<Class<?>, Map<String, Object>> entityCache = new HashMap<>();
    /**
     * Keyed by "type:id" so registering the same entity again (e.g. re-cached on a later findById within the same
     * command) replaces rather than duplicates its flush callback.
     */
    private final Map<String, Runnable> flushCallbacks = new LinkedHashMap<>();
    private final Map<String, Entity> flushEntities = new LinkedHashMap<>();
    // Snapshot of getPersistentState() as of the *first* registration for a given key -- entities
    // are only ever registered once per command (cacheOrMap()-style finders short-circuit on a
    // cache hit without re-registering), so this correctly captures "state when this command first
    // saw it," which flush() compares against to decide whether a write-back is actually needed.
    private final Map<String, Object> flushSnapshots = new LinkedHashMap<>();

    /**
     * Creates a session for one command.
     *
     * @param jdbcClient runs the data managers' SQL
     */
    public ProcessSession(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * The SQL client the data managers use.
     *
     * @return the client
     */
    public JdbcClient jdbcClient() {
        return jdbcClient;
    }

    /**
     * The entity of this type and id the session holds, if any.
     *
     * @param <T> the entity type
     * @param type the entity type
     * @param id the entity's id
     * @return the entity, or null
     */
    @SuppressWarnings("unchecked")
    public <T> T getCached(Class<T> type, String id) {
        Map<String, Object> byId = entityCache.get(type);
        return byId == null ? null : (T) byId.get(id);
    }

    /**
     * Caches an entity just written, and resets its flush snapshot, so flush() doesn't write the same change again.
     *
     * @param <T> the entity type
     * @param type the entity type
     * @param id the entity's id
     * @param entity the entity
     */
    public <T> void cache(Class<T> type, String id, T entity) {
        entityCache.computeIfAbsent(type, t -> new HashMap<>()).put(id, entity);
        String key = type.getName() + ":" + id;
        if (entity instanceof Entity flowableEntity && flushSnapshots.containsKey(key)) {
            flushSnapshots.put(key, flowableEntity.getPersistentState());
        }
    }

    /**
     * Forgets an entity, so a later lookup reads it again.
     *
     * @param type the entity type
     * @param id the entity's id
     */
    public void evict(Class<?> type, String id) {
        Map<String, Object> byId = entityCache.get(type);
        if (byId != null) {
            byId.remove(id);
        }
        String key = type.getName() + ":" + id;
        flushCallbacks.remove(key);
        flushEntities.remove(key);
        flushSnapshots.remove(key);
    }

    /**
     * Forgets these entities before a bulk delete removes their rows, so flush() doesn't update a row that's gone.
     *
     * @param type the entity type
     * @param ids the entities' ids
     */
    public void evictAll(Class<?> type, java.util.Collection<String> ids) {
        ids.forEach(id -> evict(type, id));
    }

    /**
     * Runs writeBack at flush() if the entity has changed since it was registered or last written.
     *
     * @param type the entity type
     * @param id the entity's id
     * @param entity the entity
     * @param writeBack writes the entity's changes
     */
    public void registerFlush(Class<?> type, String id, Entity entity, Runnable writeBack) {
        String key = type.getName() + ":" + id;
        flushCallbacks.put(key, writeBack);
        flushEntities.put(key, entity);
        flushSnapshots.putIfAbsent(key, entity.getPersistentState());
    }

    /** Writes back only entities changed this command, so reading one doesn't bump its revision. */
    @Override
    public void flush() {
        for (Map.Entry<String, Runnable> entry : flushCallbacks.entrySet()) {
            String key = entry.getKey();
            Entity entity = flushEntities.get(key);
            if (entity == null || !Objects.equals(entity.getPersistentState(), flushSnapshots.get(key))) {
                entry.getValue().run();
            }
        }
    }

    @Override
    public void close() {
        // no-op: connection lifecycle belongs to Spring's DataSource/transaction, not this session.
    }
}
