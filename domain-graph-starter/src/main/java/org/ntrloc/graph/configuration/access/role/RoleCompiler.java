/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.grant.CompiledGrant;
import org.ntrloc.graph.configuration.access.grant.GrantStoreReader;
import org.ntrloc.graph.configuration.access.grant.GrantsView;
import org.ntrloc.graph.configuration.access.grant.CompiledGrant.LinkListAccess;
import org.ntrloc.graph.configuration.access.grant.CompiledGrant.ReadWrite;
import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Turns a role and its holders into grants: one per (category, holder), groups staying groups. A viewer reads what it
 * includes; an editor reads and writes it, adds and removes links as it says, writes the link properties it edits,
 * deletes if it may, and executes its transitions. A creator compiles to nothing here: a new item has no categories, so
 * creates are checked against the role itself. Property groups are expanded to the properties in them now, so a
 * role including a group must be compiled again when the group changes.
 */
@Component
public class RoleCompiler {

    /** Creates the compiler. */
    public RoleCompiler() {
        // Constructor required by doclint for Javadoc purposes.
    }

    /**
     * The grants a set of roles and assignments make, in memory, as GrantStore keeps live's: a changeset's roles, read
     * without writing anything. Holding any role on a type makes it visible; a creator role allows create.
     *
     * @param roles the roles
     * @param assignments the assignments
     * @param schema the schema
     * @return the grants
     */
    public GrantsView grantsView(List<Role> roles, List<Role.Assignment> assignments, AdminSchemaView schema) {
        Map<UUID, List<Role.Assignment>> holders = new HashMap<>();
        assignments.forEach(a -> holders.computeIfAbsent(a.roleId(), k -> new ArrayList<>()).add(a));
        List<GrantStoreReader.ItemTypeGrantRecord> itemTypes = new ArrayList<>();
        List<GrantStoreReader.CategoryGrantRecord> categories = new ArrayList<>();
        List<GrantStoreReader.PropertyGrantRecord> properties = new ArrayList<>();
        List<GrantStoreReader.PropertyGrantRecord> linkProperties = new ArrayList<>();
        List<GrantStoreReader.LinkPerspectiveGrantRecord> linkLists = new ArrayList<>();
        List<GrantStoreReader.BinaryLinkGrantRecord> binaryLinks = new ArrayList<>();
        List<GrantStoreReader.PropertyGrantRecord> binaryLinkProperties = new ArrayList<>();
        List<GrantStoreReader.CategoryScopedGrantRecord> transitions = new ArrayList<>();
        List<GrantStoreReader.CategoryScopedGrantRecord> starts = new ArrayList<>();
        for (Role role : roles) {
            List<Role.Assignment> held = holders.getOrDefault(role.id(), List.of());
            for (Role.Assignment a : held) {
                itemTypes.add(new GrantStoreReader.ItemTypeGrantRecord(a.principalType(), a.principalId(), GrantStoreReader.ITEM_TYPE_READ, role.itemTypeId()));
                if (role.kind() == Kind.CREATOR) {
                    itemTypes.add(new GrantStoreReader.ItemTypeGrantRecord(a.principalType(), a.principalId(), GrantStoreReader.ITEM_TYPE_CREATE, role.itemTypeId()));
                }
            }
            for (CompiledGrant g : compile(role, held, schema)) {
                String type = g.principalType();
                UUID id = g.principalId();
                UUID category = g.categoryId();
                categories.add(new GrantStoreReader.CategoryGrantRecord(type, id, category, g.itemRead(), g.itemDelete()));
                g.properties().forEach((p, rw) -> properties.add(new GrantStoreReader.PropertyGrantRecord(type, id, category, p, rw.read(), rw.write())));
                g.linkProperties().forEach((p, rw) -> linkProperties.add(new GrantStoreReader.PropertyGrantRecord(type, id, category, p, rw.read(), rw.write())));
                g.linkLists().forEach((p, l) -> linkLists.add(new GrantStoreReader.LinkPerspectiveGrantRecord(type, id, category, p, l.create(), l.read(), l.delete())));
                g.binaryLinks().forEach((p, l) -> binaryLinks.add(new GrantStoreReader.BinaryLinkGrantRecord(type, id, category, p, l.create(), l.read(), l.delete())));
                g.binaryLinkProperties().forEach((p, rw) -> binaryLinkProperties.add(new GrantStoreReader.PropertyGrantRecord(type, id, category, p, rw.read(), rw.write())));
                g.transitionIds().forEach(t -> transitions.add(new GrantStoreReader.CategoryScopedGrantRecord(type, id, category, t)));
                g.stateMachineStartIds().forEach(m -> starts.add(new GrantStoreReader.CategoryScopedGrantRecord(type, id, category, m)));
            }
        }
        return new GrantsView(new GrantsView.Rows(itemTypes.stream().distinct().toList(), categories, properties, linkProperties, linkLists,
                binaryLinks, binaryLinkProperties, transitions, starts));
    }

    /**
     * Compiles one role into grants: one per category and holder.
     *
     * @param role the role
     * @param holders who holds it
     * @param schema the schema
     * @return the grants
     */
    public List<CompiledGrant> compile(Role role, List<Role.Assignment> holders, AdminSchemaView schema) {
        if (role.kind() == Kind.CREATOR || holders.isEmpty() || role.categoryIds().isEmpty()) return List.of();
        boolean editor = role.kind() == Kind.EDITOR;
        AdminItemDefinitionView type = schema.items().stream().filter(i -> i.id().equals(role.itemTypeId())).findFirst().orElse(null);
        if (type == null) return List.of();

        Map<UUID, ReadWrite> properties = new HashMap<>();
        for (UUID propertyId : RolePropertyLeaves.leaves(role.properties(), type.properties(), type.groups())) {
            properties.put(propertyId, new ReadWrite(true, editor));
        }
        Map<UUID, LinkListAccess> linkLists = new HashMap<>();
        Map<UUID, ReadWrite> linkProperties = new HashMap<>();
        compileLinks(role, type, schema, linkLists, linkProperties);
        Map<UUID, LinkListAccess> binaryLinks = new HashMap<>();
        Map<UUID, ReadWrite> binaryLinkProperties = new HashMap<>();
        compileBinaryLinks(role, type, schema, binaryLinks, binaryLinkProperties);

        List<CompiledGrant> grants = new ArrayList<>();
        for (UUID categoryId : role.categoryIds()) {
            for (Role.Assignment holder : holders) {
                grants.add(new CompiledGrant(categoryId, holder.principalType(), holder.principalId(), true, editor && role.canDelete(),
                        properties, linkProperties, linkLists, binaryLinkProperties, binaryLinks,
                        editor ? role.transitionIds() : Set.of(), editor ? role.stateMachineStartIds() : Set.of()));
            }
        }
        return grants;
    }

    /** Each binary link the role includes, and the binary link properties it reads or writes, as for item links. */
    private static void compileBinaryLinks(Role role, AdminItemDefinitionView type, AdminSchemaView schema,
                                           Map<UUID, LinkListAccess> binaryLinks, Map<UUID, ReadWrite> binaryLinkProperties) {
        boolean editor = role.kind() == Kind.EDITOR;
        Map<UUID, AdminBinaryLinkView> linkTypes = new HashMap<>();
        schema.binaryLinks().forEach(l -> linkTypes.put(l.id(), l));
        Map<UUID, UUID> linkTypeOfPerspective = new HashMap<>();
        type.binaryLinks().values().forEach(p -> linkTypeOfPerspective.put(p.id(), p.linkId()));
        for (Role.RoleBinaryLink link : role.binaryLinks()) {
            binaryLinks.put(link.perspectiveId(), new LinkListAccess(editor && link.canAdd(), true, editor && link.canRemove()));
            AdminBinaryLinkView linkType = linkTypes.get(linkTypeOfPerspective.get(link.perspectiveId()));
            if (linkType == null) continue;
            for (UUID propertyId : RolePropertyLeaves.leaves(link.addProperties(), linkType.properties(), linkType.groups())) {
                binaryLinkProperties.merge(propertyId, new ReadWrite(true, false), ReadWrite::or);
            }
            for (UUID propertyId : RolePropertyLeaves.leaves(link.properties(), linkType.properties(), linkType.groups())) {
                binaryLinkProperties.merge(propertyId, new ReadWrite(true, editor && link.canEdit()), ReadWrite::or);
            }
        }
    }

    /** Each link list the role includes, and the link properties it reads or writes. */
    private static void compileLinks(Role role, AdminItemDefinitionView type, AdminSchemaView schema,
                                     Map<UUID, LinkListAccess> linkLists, Map<UUID, ReadWrite> linkProperties) {
        boolean editor = role.kind() == Kind.EDITOR;
        Map<UUID, AdminLinkView> links = new HashMap<>();
        schema.links().forEach(l -> links.put(l.id(), l));
        Map<UUID, UUID> linkTypeOfPerspective = new HashMap<>();
        if (type.links() != null) type.links().values().forEach(list -> list.forEach(p -> linkTypeOfPerspective.put(p.id(), p.linkId())));
        for (Role.RoleLink link : role.links()) {
            linkLists.put(link.perspectiveId(), new LinkListAccess(editor && link.canAdd(), true, editor && link.canRemove()));
            AdminLinkView linkType = links.get(linkTypeOfPerspective.get(link.perspectiveId()));
            if (linkType == null) continue;
            // An editor writes the properties it edits; those it only sets when adding a link, it reads.
            for (UUID propertyId : RolePropertyLeaves.leaves(link.addProperties(), linkType.properties(), linkType.groups())) {
                linkProperties.merge(propertyId, new ReadWrite(true, false), ReadWrite::or);
            }
            for (UUID propertyId : RolePropertyLeaves.leaves(link.properties(), linkType.properties(), linkType.groups())) {
                linkProperties.merge(propertyId, new ReadWrite(true, editor && link.canEdit()), ReadWrite::or);
            }
        }
    }
}
