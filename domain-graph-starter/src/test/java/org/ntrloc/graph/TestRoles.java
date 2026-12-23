/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph;

import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.role.RoleService;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Access for tests, the only way there is: through roles (docs/ntrloc-roles-plan.md A.4). Reads as what a
 * test means, e.g. {@code roles.editor(productType).categories(c).properties(name).deletes().grantToUser(u)}.
 * Each role gets a unique name; real roles, real compilation, real grants.
 */
@Component
public class TestRoles {

    private final RoleService roleService;
    private final AccessService accessService;

    public TestRoles(RoleService roleService, AccessService accessService) {
        this.roleService = roleService;
        this.accessService = accessService;
    }

    public Builder viewer(UUID itemTypeId) {
        return new Builder(itemTypeId, Kind.VIEWER);
    }

    public Builder editor(UUID itemTypeId) {
        return new Builder(itemTypeId, Kind.EDITOR);
    }

    public Builder creator(UUID itemTypeId) {
        return new Builder(itemTypeId, Kind.CREATOR);
    }

    /** A category of this item type, for a role to name. */
    public UUID category(UUID itemTypeId) {
        return accessService.createCategory("test-" + UUID.randomUUID(), "test", "ITEM_TYPE", itemTypeId).id();
    }

    /** Makes the type visible to the principal and nothing more: a viewer role over a category no item carries. */
    public Role typeVisibleTo(UUID itemTypeId, String principalType, UUID principalId) {
        return viewer(itemTypeId).categories(category(itemTypeId)).grantTo(principalType, principalId);
    }

    public final class Builder {
        private final UUID itemTypeId;
        private final Kind kind;
        private final Set<UUID> categories = new LinkedHashSet<>();
        private final List<RoleProperty> properties = new ArrayList<>();
        private final List<RoleLink> links = new ArrayList<>();
        private final List<RoleBinaryLink> binaryLinks = new ArrayList<>();
        private final Set<UUID> transitions = new LinkedHashSet<>();
        private final Set<UUID> starts = new LinkedHashSet<>();
        private boolean deletes;

        private Builder(UUID itemTypeId, Kind kind) {
            this.itemTypeId = itemTypeId;
            this.kind = kind;
        }

        public Builder categories(UUID... categoryIds) {
            categories.addAll(List.of(categoryIds));
            return this;
        }

        public Builder properties(UUID... propertyIds) {
            for (UUID id : propertyIds) properties.add(RoleProperty.property(id));
            return this;
        }

        public Builder propertyGroup(UUID groupId) {
            properties.add(RoleProperty.group(groupId));
            return this;
        }

        public Builder allowedValues(UUID propertyId, String... values) {
            properties.add(new RoleProperty(propertyId, null, Set.of(values), null));
            return this;
        }

        public Builder prefill(UUID propertyId, String json) {
            properties.add(new RoleProperty(propertyId, null, Set.of(), json));
            return this;
        }

        /**
         * A link list: read for a viewer; for a creator, permitted; for an editor, also add and/or remove, and the
         * link properties both set when adding (if it adds) and changed on existing links. {@link #link(RoleLink)}
         * grants an editor's adding and editing separately.
         */
        public Builder link(UUID perspectiveId, boolean canAdd, boolean canRemove, UUID... linkPropertyIds) {
            return link(perspectiveId, canAdd, canRemove, Set.of(), linkPropertyIds);
        }

        public Builder link(UUID perspectiveId, boolean canAdd, boolean canRemove, Set<UUID> farCategories, UUID... linkPropertyIds) {
            List<RoleProperty> linkProperties = new ArrayList<>();
            for (UUID id : linkPropertyIds) linkProperties.add(RoleProperty.property(id));
            if (kind != Kind.EDITOR) return link(RoleLink.of(perspectiveId, farCategories, linkProperties));
            return link(new RoleLink(perspectiveId, canAdd, !linkProperties.isEmpty(), canRemove, farCategories, linkProperties,
                    canAdd ? linkProperties : List.of()));
        }

        public Builder link(RoleLink link) {
            links.add(link);
            return this;
        }

        public Builder binaryLink(RoleBinaryLink link) {
            binaryLinks.add(link);
            return this;
        }

        public Builder deletes() {
            deletes = true;
            return this;
        }

        public Builder transitions(UUID... transitionIds) {
            transitions.addAll(List.of(transitionIds));
            return this;
        }

        public Builder starts(UUID... stateMachineIds) {
            starts.addAll(List.of(stateMachineIds));
            return this;
        }

        public Role create() {
            return roleService.createRole(new Role(null, itemTypeId, kind.name().toLowerCase() + " " + UUID.randomUUID(), null, kind,
                    deletes, categories, properties, links, binaryLinks, transitions, starts));
        }

        public Role grantTo(String principalType, UUID principalId) {
            Role role = create();
            roleService.assign(role.id(), principalType, principalId);
            return role;
        }

        public Role grantToUser(UUID userId) {
            return grantTo("USER", userId);
        }

        public Role grantToGroup(UUID groupId) {
            return grantTo("USER_GROUP", groupId);
        }
    }
}
