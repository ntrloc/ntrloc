/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

/**
 * This node's schema cache was rebuilt: after a schema change here or on another node, or the database being replaced.
 * Caches of what follows from the schema (revisions) drop what they hold.
 */
@SuppressWarnings("java:S2094")
public record SchemaCacheRebuilt() {}
