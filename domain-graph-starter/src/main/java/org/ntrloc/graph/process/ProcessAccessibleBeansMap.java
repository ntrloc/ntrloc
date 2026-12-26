/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import org.springframework.context.ApplicationContext;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

/**
 * The beans process and decision expressions can resolve: only those marked @ProcessAccessible, collected once at
 * startup. Replaces Flowable's default map, which exposes every bean in the context by name; any other bean fails to
 * resolve exactly as a typo would.
 */
public class ProcessAccessibleBeansMap implements Map<Object, Object> {

    private final Map<Object, Object> beans;

    /**
     * Collects the beans marked ProcessAccessible.
     *
     * @param applicationContext where the beans are found
     */
    public ProcessAccessibleBeansMap(ApplicationContext applicationContext) {
        this.beans = Map.copyOf(applicationContext.getBeansWithAnnotation(ProcessAccessible.class));
    }

    @Override
    public Object get(Object key) {
        return beans.get(key);
    }

    @Override
    public boolean containsKey(Object key) {
        return beans.containsKey(key);
    }

    @Override
    public int size() {
        return beans.size();
    }

    @Override
    public boolean isEmpty() {
        return beans.isEmpty();
    }

    @Override
    public boolean containsValue(Object value) {
        return beans.containsValue(value);
    }

    @Override
    public Set<Object> keySet() {
        return beans.keySet();
    }

    @Override
    public Collection<Object> values() {
        return beans.values();
    }

    @Override
    public Set<Map.Entry<Object, Object>> entrySet() {
        return beans.entrySet();
    }

    @Override
    public Object put(Object key, Object value) {
        throw new UnsupportedOperationException(
                "Process-accessible beans are fixed at startup, from @ProcessAccessible-annotated components");
    }

    @Override
    public void putAll(Map<?, ?> m) {
        throw new UnsupportedOperationException(
                "Process-accessible beans are fixed at startup, from @ProcessAccessible-annotated components");
    }

    @Override
    public Object remove(Object key) {
        throw new UnsupportedOperationException(
                "Process-accessible beans are fixed at startup, from @ProcessAccessible-annotated components");
    }

    @Override
    public void clear() {
        throw new UnsupportedOperationException(
                "Process-accessible beans are fixed at startup, from @ProcessAccessible-annotated components");
    }
}
