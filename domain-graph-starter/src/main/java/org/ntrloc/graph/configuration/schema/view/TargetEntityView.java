/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view;

/**
 * What's at the far end of a link.
 *
 * @param name its name
 * @param kind what it is: an item type or a trait
 */
public record TargetEntityView(String name, String kind) {
}
