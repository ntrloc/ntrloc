/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyGroupView;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The properties a role includes, as leaf properties: each property as itself, each group as every property under it
 * (nested groups included). Shared by compilation (RoleCompiler) and create checks (RoleChecks).
 */
public final class RolePropertyLeaves {

    private RolePropertyLeaves() {
    }

    /**
     * The leaf properties included, among those of the container (an item type or a link type).
     *
     * @param roleProperties what the role includes
     * @param properties the container's properties
     * @param groups the container's groups
     * @return the leaves' ids
     */
    public static Set<UUID> leaves(List<RoleProperty> roleProperties, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        Set<UUID> known = new LinkedHashSet<>();
        properties.forEach(p -> known.add(p.id()));
        Map<UUID, Set<UUID>> leavesByGroup = new HashMap<>();
        collect(groups, known, leavesByGroup);

        Set<UUID> result = new LinkedHashSet<>();
        for (RoleProperty roleProperty : roleProperties) {
            if (roleProperty.propertyId() != null) {
                if (known.contains(roleProperty.propertyId())) result.add(roleProperty.propertyId());
            } else {
                result.addAll(leavesByGroup.getOrDefault(roleProperty.propertyGroupId(), Set.of()));
            }
        }
        return result;
    }

    /**
     * Every leaf property of the container, by id.
     *
     * @param properties the container's properties
     * @param groups the container's groups
     * @return the leaves
     */
    public static Map<UUID, AdminPropertyDefinitionView> allLeaves(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        Map<UUID, AdminPropertyDefinitionView> all = new HashMap<>();
        properties.forEach(p -> all.put(p.id(), p));
        addGroupLeaves(groups, all);
        return all;
    }

    private static void addGroupLeaves(List<AdminPropertyGroupView> groups, Map<UUID, AdminPropertyDefinitionView> all) {
        for (AdminPropertyGroupView group : groups) {
            group.properties().forEach(p -> all.put(p.id(), p));
            addGroupLeaves(group.groups(), all);
        }
    }

    private static Set<UUID> collect(List<AdminPropertyGroupView> groups, Set<UUID> known, Map<UUID, Set<UUID>> leavesByGroup) {
        Set<UUID> all = new LinkedHashSet<>();
        for (AdminPropertyGroupView group : groups) {
            Set<UUID> leaves = new LinkedHashSet<>();
            group.properties().forEach(p -> leaves.add(p.id()));
            leaves.addAll(collect(group.groups(), known, leavesByGroup));
            known.addAll(leaves);
            leavesByGroup.put(group.id(), leaves);
            all.addAll(leaves);
        }
        return all;
    }
}
