/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view;

/**
 * A field a collection can be sorted on.
 *
 * @param name its name
 * @param system whether it's a system field rather than a property
 */
public record SortableFieldView(String name, boolean system) {}
