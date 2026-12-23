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
 * A clone's new ids for the elements its original creates (groups, roles, categories), as old id to new
 * (docs/ntrloc-changesets-plan.md step 5.8). Ids are UUIDs, unique across everything, so a reference to a created
 * element is found by its text wherever it appears: an id column, an element key, or a role's or pipeline's JSON.
 */
public record ChangesetIdMap(Map<UUID, UUID> ids) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public ChangesetIdMap {
        ids = Map.copyOf(ids);
    }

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

    /** The value with every created element's id replaced, through its JSON. */
    public <T> T value(T value, Class<T> type) {
        if (value == null || ids.isEmpty()) return value;
        return JSON.readValue(text(JSON.writeValueAsString(value)), type);
    }

    /** As a JSON object of old id to new, for remapping id columns in SQL: COALESCE((CAST(:ids AS jsonb) ->> col::text)::uuid, col). */
    public String json() {
        Map<String, String> asText = new LinkedHashMap<>();
        ids.forEach((k, v) -> asText.put(k.toString(), v.toString()));
        return JSON.writeValueAsString(asText);
    }
}
