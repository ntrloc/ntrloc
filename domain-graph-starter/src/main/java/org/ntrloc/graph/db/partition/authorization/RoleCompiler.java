package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.CompiledGrant;
import org.ntrloc.graph.db.partition.authorization.repository.CompiledGrant.LinkListAccess;
import org.ntrloc.graph.db.partition.authorization.repository.CompiledGrant.ReadWrite;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.PropertyCover;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminLinkView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Turns a role and its holders into grants (docs/ntrloc-roles-plan.md A.3): one per (category, holder),
 * groups staying groups. A viewer reads what it covers; an editor reads and writes it, adds and removes
 * links as it says, deletes if it may, and executes its transitions. A creator compiles to nothing here:
 * a new item has no categories, so creates are checked against the role itself (B.2). Property groups are
 * expanded to the properties in them now, so a role covering a group must be compiled again when the
 * group changes.
 */
@Component
public class RoleCompiler {

    public List<CompiledGrant> compile(Role role, List<Role.Assignment> holders, AdminSchemaView schema) {
        if (role.kind() == Kind.CREATOR || holders.isEmpty() || role.categoryIds().isEmpty()) return List.of();
        boolean editor = role.kind() == Kind.EDITOR;
        AdminItemDefinitionView type = schema.items().stream().filter(i -> i.id().equals(role.itemTypeId())).findFirst().orElse(null);
        if (type == null) return List.of();

        Map<UUID, ReadWrite> properties = new HashMap<>();
        for (UUID propertyId : expand(role.properties(), type.properties(), type.groups())) {
            properties.put(propertyId, new ReadWrite(true, editor));
        }
        Map<UUID, LinkListAccess> linkLists = new HashMap<>();
        Map<UUID, ReadWrite> linkProperties = new HashMap<>();
        Map<UUID, AdminLinkView> links = new HashMap<>();
        schema.links().forEach(l -> links.put(l.id(), l));
        Map<UUID, UUID> linkTypeOfPerspective = new HashMap<>();
        if (type.links() != null) type.links().values().forEach(list -> list.forEach(p -> linkTypeOfPerspective.put(p.id(), p.linkId())));
        for (Role.LinkCover link : role.links()) {
            linkLists.put(link.perspectiveId(), new LinkListAccess(editor && link.canAdd(), true, editor && link.canRemove()));
            AdminLinkView linkType = links.get(linkTypeOfPerspective.get(link.perspectiveId()));
            if (linkType == null) continue;
            for (UUID propertyId : expand(link.properties(), linkType.properties(), linkType.groups())) {
                linkProperties.put(propertyId, new ReadWrite(true, editor));
            }
        }

        List<CompiledGrant> grants = new ArrayList<>();
        for (UUID categoryId : role.categoryIds()) {
            for (Role.Assignment holder : holders) {
                grants.add(new CompiledGrant(categoryId, holder.principalType(), holder.principalId(), true, editor && role.canDelete(),
                        properties, linkProperties, linkLists,
                        editor ? role.transitionIds() : Set.of(), editor ? role.stateMachineStartIds() : Set.of()));
            }
        }
        return grants;
    }

    // The leaf properties covered: each property as itself, each group as every property under it.
    private static Set<UUID> expand(List<PropertyCover> covers, List<AdminPropertyDefinitionView> properties,
                                    List<AdminPropertyGroupView> groups) {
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
