/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/** A group with something in it the caller can read. */
public record ProjectionPropertyGroupView(String name, @Nullable String description, List<ProjectionPropertyView> properties,
                                          List<ProjectionPropertyGroupView> groups) {
}
