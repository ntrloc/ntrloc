/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A role as an admin authors it: one item type, a kind, and what it includes. Grants are compiled from roles; nothing
 * else grants anything. The kind decides what each part means.
 *
 * @param id the role
 * @param itemTypeId the item type
 * @param name its name
 * @param description its description
 * @param kind what it is for
 * @param canDelete whether an editor may delete items
 * @param categoryIds the categories it covers
 * @param properties the properties it includes
 * @param links the link lists it includes
 * @param binaryLinks the binary links it includes
 * @param transitionIds the transitions an editor may take
 * @param stateMachineStartIds the state machines an editor may start
 */
public record Role(UUID id, UUID itemTypeId, String name, String description, Kind kind, boolean canDelete,
                   Set<UUID> categoryIds, List<RoleProperty> properties, List<RoleLink> links, List<RoleBinaryLink> binaryLinks,
                   Set<UUID> transitionIds, Set<UUID> stateMachineStartIds) {

    /** What a role is for. */
    public enum Kind {
        /** Sees items. */
        VIEWER,

        /** Sees and changes items. */
        EDITOR,

        /** Creates items. */
        CREATOR
    }

    /** Copies the sets and lists. */
    public Role {
        categoryIds = Set.copyOf(categoryIds);
        properties = List.copyOf(properties);
        links = List.copyOf(links);
        binaryLinks = binaryLinks == null ? List.of() : List.copyOf(binaryLinks);
        transitionIds = Set.copyOf(transitionIds);
        stateMachineStartIds = Set.copyOf(stateMachineStartIds);
    }

    /**
     * A role that includes no binary links.
     *
     * @param id the role
     * @param itemTypeId the item type
     * @param name its name
     * @param description its description
     * @param kind what it is for
     * @param canDelete whether an editor may delete items
     * @param categoryIds the categories it covers
     * @param properties the properties it includes
     * @param links the link lists it includes
     * @param transitionIds the transitions an editor may take
     * @param stateMachineStartIds the state machines an editor may start
     */
    public Role(UUID id, UUID itemTypeId, String name, String description, Kind kind, boolean canDelete,
                Set<UUID> categoryIds, List<RoleProperty> properties, List<RoleLink> links,
                Set<UUID> transitionIds, Set<UUID> stateMachineStartIds) {
        this(id, itemTypeId, name, description, kind, canDelete, categoryIds, properties, links, List.of(), transitionIds,
                stateMachineStartIds);
    }

    /**
     * The same role with another id (the store assigns ids).
     *
     * @param newId the id
     * @return the role
     */
    public Role withId(UUID newId) {
        return new Role(newId, itemTypeId, name, description, kind, canDelete, categoryIds, properties, links, binaryLinks,
                transitionIds, stateMachineStartIds);
    }

    /**
     * A property or property group the role includes (exactly one of the two ids), with the allowed values of
     * a controlled-list property (empty: any) and a creator's pre-fill as JSON (null: none).
     *
     * @param propertyId the property
     * @param propertyGroupId the property group
     * @param allowedValues for a controlled-list property, the values allowed; empty for any
     * @param prefillJson a creator's pre-fill, as JSON; null for none
     */
    public record RoleProperty(UUID propertyId, UUID propertyGroupId, Set<String> allowedValues, String prefillJson) {
        /** Requires exactly one of the two ids. */
        public RoleProperty {
            if ((propertyId == null) == (propertyGroupId == null)) {
                throw new IllegalArgumentException("exactly one of propertyId and propertyGroupId");
            }
            allowedValues = Set.copyOf(allowedValues);
        }

        /**
         * A property, with any value and no pre-fill.
         *
         * @param propertyId the property
         * @return the property
         */
        public static RoleProperty property(UUID propertyId) {
            return new RoleProperty(propertyId, null, Set.of(), null);
        }

        /**
         * A property group, with any value and no pre-fill.
         *
         * @param propertyGroupId the property group
         * @return the group
         */
        public static RoleProperty group(UUID propertyGroupId) {
            return new RoleProperty(null, propertyGroupId, Set.of(), null);
        }
    }

    /**
     * A link list (perspective) the role includes, with the categories the far item must carry (empty: any) and
     * the link properties included -- what {@code properties} means depends on the kind: a viewer sees them, a
     * creator sets them on the links it creates the item with, an editor changes them on existing links (with
     * {@code canEdit}). An editor's other grants are its own: {@code canAdd} with {@code addProperties}, the
     * link properties it may set on a link it adds (required ones always, and needn't be listed), and
     * {@code canRemove}.
     *
     * @param perspectiveId the perspective
     * @param canAdd whether an editor may add links
     * @param canEdit whether an editor may edit link properties
     * @param canRemove whether an editor may remove links
     * @param farCategoryIds the categories the far item must carry; empty for any
     * @param properties the link properties included
     * @param addProperties the link properties an editor sets when adding
     */
    public record RoleLink(UUID perspectiveId, boolean canAdd, boolean canEdit, boolean canRemove, Set<UUID> farCategoryIds,
                            List<RoleProperty> properties, List<RoleProperty> addProperties) {
        /** Copies the sets and lists. */
        public RoleLink {
            farCategoryIds = Set.copyOf(farCategoryIds);
            properties = List.copyOf(properties);
            addProperties = List.copyOf(addProperties);
        }

        /**
         * A viewer's or creator's link list, which only includes it and its properties.
         *
         * @param perspectiveId the perspective
         * @param farCategoryIds the categories the far item must carry; empty for any
         * @param properties the link properties included
         * @return the link list
         */
        public static RoleLink of(UUID perspectiveId, Set<UUID> farCategoryIds, List<RoleProperty> properties) {
            return new RoleLink(perspectiveId, false, false, false, farCategoryIds, properties, List.of());
        }
    }

    /**
     * A binary link (its item end's perspective) the role includes, apart from its item links. The flags and properties
     * mean what a {@link RoleLink}'s do; binaries have no categories, so there are none for the far end.
     *
     * @param perspectiveId the perspective
     * @param canAdd whether an editor may add links
     * @param canEdit whether an editor may edit link properties
     * @param canRemove whether an editor may remove links
     * @param properties the link properties included
     * @param addProperties the link properties an editor sets when adding
     */
    public record RoleBinaryLink(UUID perspectiveId, boolean canAdd, boolean canEdit, boolean canRemove,
                                 List<RoleProperty> properties, List<RoleProperty> addProperties) {
        /** Treats unset lists as empty. */
        public RoleBinaryLink {
            properties = properties == null ? List.of() : List.copyOf(properties);
            addProperties = addProperties == null ? List.of() : List.copyOf(addProperties);
        }

        /**
         * A viewer's or creator's binary link, which only includes it and its properties.
         *
         * @param perspectiveId the perspective
         * @param properties the link properties included
         * @return the binary link
         */
        public static RoleBinaryLink of(UUID perspectiveId, List<RoleProperty> properties) {
            return new RoleBinaryLink(perspectiveId, false, false, false, properties, List.of());
        }
    }

    /**
     * A holder of a role: a user ({@code USER}) or a group ({@code USER_GROUP}).
     *
     * @param roleId the role
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     */
    public record Assignment(UUID roleId, String principalType, UUID principalId) {}
}
