package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.Role.PropertyCover;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyGroupView;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// What a role's property covers reach, in leaf properties: each property as itself, each group as every property
// under it (nested groups included). Shared by compilation (RoleCompiler) and create checks (CreatorRoleCheck).
final class RoleCoverage {

    private RoleCoverage() {
    }

    /** The leaf properties covered, among those of the container (an item type or a link type). */
    static Set<UUID> leaves(List<PropertyCover> covers, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        Set<UUID> known = new LinkedHashSet<>();
        properties.forEach(p -> known.add(p.id()));
        Map<UUID, Set<UUID>> leavesByGroup = new HashMap<>();
        collect(groups, known, leavesByGroup);

        Set<UUID> result = new LinkedHashSet<>();
        for (PropertyCover cover : covers) {
            if (cover.propertyId() != null) {
                if (known.contains(cover.propertyId())) result.add(cover.propertyId());
            } else {
                result.addAll(leavesByGroup.getOrDefault(cover.propertyGroupId(), Set.of()));
            }
        }
        return result;
    }

    /** Every leaf property of the container, by id. */
    static Map<UUID, AdminPropertyDefinitionView> allLeaves(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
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
