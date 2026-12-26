/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gives each refId in a pipeline save (new-block-N, new-condition-N, which the editor uses until ids exist) one new id,
 * everywhere it appears, values and layout keys alike.
 */
public final class PipelineRefIds {

    private static final Pattern REF_ID = Pattern.compile("new-(?:block|condition|otherwise)-\\d+");

    private final Map<String, String> ids = new HashMap<>();

    private PipelineRefIds() {
    }

    /**
     * A pipeline's JSON with the editor's refIds replaced by ids.
     *
     * @param node the pipeline JSON
     * @return the JSON
     */
    public static JsonNode resolve(JsonNode node) {
        return new PipelineRefIds().resolved(node);
    }

    private JsonNode resolved(JsonNode node) {
        if (node instanceof ObjectNode object) {
            ObjectNode result = object.objectNode();
            for (var entry : object.properties()) {
                result.set(replaced(entry.getKey()), resolved(entry.getValue()));
            }
            return result;
        }
        if (node instanceof ArrayNode array) {
            ArrayNode result = array.arrayNode();
            array.forEach(element -> result.add(resolved(element)));
            return result;
        }
        if (node != null && node.isString()) {
            String text = node.asString();
            String replaced = replaced(text);
            return replaced.equals(text) ? node : StringNode.valueOf(replaced);
        }
        return node;
    }

    private String replaced(String text) {
        Matcher matcher = REF_ID.matcher(text);
        if (!matcher.find()) return text;
        return matcher.replaceAll(match -> ids.computeIfAbsent(match.group(), _ -> UUID.randomUUID().toString()));
    }
}
