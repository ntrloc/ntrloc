/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.ntrloc.graph.configuration.schema.view.DefinedInView;

import java.util.List;
import java.util.UUID;

/**
 * A property group: a place in the tree holding properties and groups, with no value and no grants of its own.
 * definedIn: the trait or supertype it came from.
 *
 * @param id the group
 * @param name its name
 * @param description its description
 * @param definedIn where it's inherited from
 * @param properties its properties
 * @param groups its groups
 */
public record AdminPropertyGroupView(
        UUID id, String name, String description, DefinedInView definedIn,
        List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups
) {

    /**
     * The same group, inherited from elsewhere.
     *
     * @param definedIn where from
     * @return the group
     */
    public AdminPropertyGroupView withDefinedIn(DefinedInView definedIn) {
        return new AdminPropertyGroupView(id, name, description, definedIn, properties, groups);
    }

    /**
     * The same group, holding these.
     *
     * @param properties its properties
     * @param groups its groups
     * @return the group
     */
    public AdminPropertyGroupView withChildren(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        return new AdminPropertyGroupView(id, name, description, definedIn, properties, groups);
    }
}
