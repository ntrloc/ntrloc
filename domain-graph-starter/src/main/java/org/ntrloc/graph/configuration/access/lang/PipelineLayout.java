/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.Map;

/**
 * How a pipeline is drawn: each element's position, keyed as the editor names its nodes, and the bend of each edge the
 * admin adjusted. Never read by evaluation, and not checked against the pipeline: a stray entry is harmless.
 */
public record PipelineLayout(Map<String, Point> positions, Map<String, Double> edgeBends) {

    public PipelineLayout {
        if (positions == null) positions = Map.of();
        if (edgeBends == null) edgeBends = Map.of();
    }
}
