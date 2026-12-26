/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * A group with something in it the caller may set when creating.
 *
 * @param name its name
 * @param description its description
 * @param properties what may be set in it
 * @param groups its groups
 */
public record CreatePropertyGroupView(String name, @Nullable String description, List<CreatePropertyView> properties,
                                      List<CreatePropertyGroupView> groups) {
}
