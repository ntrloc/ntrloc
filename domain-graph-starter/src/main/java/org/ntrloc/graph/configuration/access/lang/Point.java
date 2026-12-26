/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

/**
 * A node's position in a pipeline diagram -- purely visual, never read by PipelineEvaluator or WatchDerivation. Plain
 * coordinates, not pixel/unit-specific; the editor that writes them owns what coordinate system they're in.
 *
 * @param x the horizontal coordinate
 * @param y the vertical coordinate
 */
public record Point(double x, double y) {
}
