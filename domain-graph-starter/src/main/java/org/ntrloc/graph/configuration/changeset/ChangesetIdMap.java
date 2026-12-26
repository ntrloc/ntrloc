/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A clone's new ids for the elements its original creates (groups, roles, categories), as old id to new. Ids are UUIDs,
 * unique across everything, so a reference to a created element is found by its text wherever it appears: an id column,
 * an element key, or a role's or pipeline's JSON.
 *
 * @param ids new ids, by old id
 */
public record ChangesetIdMap(Map<UUID, UUID> ids) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Copies the ids. */
    public ChangesetIdMap {
        ids = Map.copyOf(ids);
    }

    /**
     * An id, replaced if it's a created element's.
     *
     * @param id the id; may be null
     * @return the new id, or the id itself
     */
    public UUID id(UUID id) {
        return id == null ? null : ids.getOrDefault(id, id);
    }

    /** The text with every created element's id replaced by the clone's. */
    String text(String text) {
        if (text == null) return null;
        String result = text;
        for (Map.Entry<UUID, UUID> e : ids.entrySet()) result = result.replace(e.getKey().toString(), e.getValue().toString());
        return result;
    }

    /**
     * The value with every created element's id replaced, through its JSON.
     *
     * @param <T> the value's type
     * @param value the value; may be null
     * @param type its type, for reading it back
     * @return the value, with ids replaced
     */
    public <T> T value(T value, Class<T> type) {
        if (value == null || ids.isEmpty()) return value;
        return JSON.readValue(text(JSON.writeValueAsString(value)), type);
    }

    /**
     * As a JSON object of old id to new, for remapping id columns in SQL: COALESCE((CAST(:ids AS jsonb) ->> col::text)::uuid, col).
     *
     * @return the JSON
     */
    public String json() {
        Map<String, String> asText = new LinkedHashMap<>();
        ids.forEach((k, v) -> asText.put(k.toString(), v.toString()));
        return JSON.writeValueAsString(asText);
    }
}
