/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.Map;

/**
 * Which links to expand, and which of theirs in turn. Absent: every direct link, one hop; a map: only those
 * perspectives.
 */
public record LinkProjectionSpec(@Nullable Map<String, LinkProjectionSpec> links) {}
