/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.role.RoleAdminController.BinaryLinkBody;
import org.ntrloc.graph.configuration.access.role.RoleAdminController.LinkBody;
import org.ntrloc.graph.configuration.access.role.RoleAdminController.PropertyBody;
import org.ntrloc.graph.configuration.access.role.RoleAdminController.RoleBody;
import org.ntrloc.graph.configuration.access.role.RoleAdminController.RoleView;
import org.ntrloc.graph.configuration.access.role.RoleAdminController.AssignmentView;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The role API's shapes (RoleAdminController's records) to and from a Role: live's API and a changeset's share them. */
public final class RoleApi {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private RoleApi() {
    }


    /**
     * A role from a request body.
     *
     * @param id its id
     * @param body the body
     * @return the role
     */
    public static Role role(UUID id, RoleBody body) {
        if (body.kind() == null) throw new IllegalArgumentException("kind is required");
        return new Role(id, body.itemTypeId(), body.name(), body.description(), body.kind(), Boolean.TRUE.equals(body.canDelete()),
                orEmpty(body.categoryIds()), roleProperties(body.properties()),
                orEmpty(body.links()).stream().map(l -> new RoleLink(l.perspectiveId(), Boolean.TRUE.equals(l.canAdd()),
                        Boolean.TRUE.equals(l.canEdit()), Boolean.TRUE.equals(l.canRemove()), orEmpty(l.farCategoryIds()),
                        roleProperties(l.properties()), roleProperties(l.addProperties()))).toList(),
                orEmpty(body.binaryLinks()).stream().map(l -> new RoleBinaryLink(l.perspectiveId(), Boolean.TRUE.equals(l.canAdd()),
                        Boolean.TRUE.equals(l.canEdit()), Boolean.TRUE.equals(l.canRemove()),
                        roleProperties(l.properties()), roleProperties(l.addProperties()))).toList(),
                orEmpty(body.transitionIds()), orEmpty(body.stateMachineStartIds()));
    }

    private static List<RoleProperty> roleProperties(List<PropertyBody> bodies) {
        return orEmpty(bodies).stream().map(p -> {
            if ((p.propertyId() == null) == (p.propertyGroupId() == null)) {
                throw new IllegalArgumentException("each property needs exactly one of propertyId and propertyGroupId");
            }
            String prefill = p.prefill() == null || p.prefill().isNull() ? null : JSON.writeValueAsString(p.prefill());
            return new RoleProperty(p.propertyId(), p.propertyGroupId(), orEmpty(p.allowedValues()), prefill);
        }).toList();
    }

    /**
     * A role as the API shows it.
     *
     * @param role the role
     * @param assignments who holds it
     * @return the view
     */
    public static RoleView view(Role role, List<Role.Assignment> assignments) {
        return view(role, assignments, null);
    }

    /**
     * Who the body says holds the role, for the role (its id).
     *
     * @param roleId the role
     * @param body the body
     * @return the assignments
     */
    public static List<Role.Assignment> assignments(UUID roleId, RoleBody body) {
        return body.assignments() == null ? List.of() : body.assignments().stream()
                .map(a -> new Role.Assignment(roleId, a.principalType(), a.principalId())).toList();
    }

    /**
     * A role as the API shows it in a changeset, with its version.
     *
     * @param role the role
     * @param assignments who holds it
     * @param version its version
     * @return the view
     */
    public static RoleView view(Role role, List<Role.Assignment> assignments, String version) {
        return new RoleView(role.id(), role.itemTypeId(), role.name(), role.description(), role.kind(), role.canDelete(),
                role.categoryIds(), bodies(role.properties()),
                role.links().stream().map(l -> new LinkBody(l.perspectiveId(), l.canAdd(), l.canEdit(), l.canRemove(),
                        l.farCategoryIds(), bodies(l.properties()), bodies(l.addProperties()))).toList(),
                role.binaryLinks().stream().map(l -> new BinaryLinkBody(l.perspectiveId(), l.canAdd(), l.canEdit(), l.canRemove(),
                        bodies(l.properties()), bodies(l.addProperties()))).toList(),
                role.transitionIds(), role.stateMachineStartIds(),
                assignments.stream().map(a -> new AssignmentView(a.principalType(), a.principalId())).toList(), version);
    }

    private static List<PropertyBody> bodies(List<RoleProperty> roleProperties) {
        return roleProperties.stream().map(c -> new PropertyBody(c.propertyId(), c.propertyGroupId(), c.allowedValues(),
                c.prefillJson() == null ? null : JSON.readTree(c.prefillJson()))).toList();
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static <T> Set<T> orEmpty(Set<T> set) {
        return set == null ? Set.of() : set;
    }
}
