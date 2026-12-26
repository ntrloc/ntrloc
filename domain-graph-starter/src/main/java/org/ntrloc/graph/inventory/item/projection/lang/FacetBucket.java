/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

/**
 * One value of a facet, and how many items hold it.
 *
 * @param value the value
 * @param label how it's shown: a controlled list's label, a state's name, or the value
 * @param count how many items hold it
 */
public record FacetBucket(String value, String label, long count) {}
