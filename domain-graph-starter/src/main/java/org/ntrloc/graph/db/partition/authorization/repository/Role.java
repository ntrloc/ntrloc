package org.ntrloc.graph.db.partition.authorization.repository;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A role as an admin authors it (docs/ntrloc-roles-plan.md): one item type, a kind, and what it includes.
 * Grants are compiled from roles; nothing else grants anything. The kind decides what each part means.
 */
public record Role(UUID id, UUID itemTypeId, String name, String description, Kind kind, boolean canDelete,
                   Set<UUID> categoryIds, List<RoleProperty> properties, List<RoleLink> links,
                   Set<UUID> transitionIds, Set<UUID> stateMachineStartIds) {

    public enum Kind { VIEWER, EDITOR, CREATOR }

    public Role {
        categoryIds = Set.copyOf(categoryIds);
        properties = List.copyOf(properties);
        links = List.copyOf(links);
        transitionIds = Set.copyOf(transitionIds);
        stateMachineStartIds = Set.copyOf(stateMachineStartIds);
    }

    /** The same role with another id (the store assigns ids). */
    public Role withId(UUID newId) {
        return new Role(newId, itemTypeId, name, description, kind, canDelete, categoryIds, properties, links,
                transitionIds, stateMachineStartIds);
    }

    /**
     * A property or property group the role includes (exactly one of the two ids), with the allowed values of
     * a controlled-list property (empty: any) and a creator's pre-fill as JSON (null: none).
     */
    public record RoleProperty(UUID propertyId, UUID propertyGroupId, Set<String> allowedValues, String prefillJson) {
        public RoleProperty {
            if ((propertyId == null) == (propertyGroupId == null)) {
                throw new IllegalArgumentException("exactly one of propertyId and propertyGroupId");
            }
            allowedValues = Set.copyOf(allowedValues);
        }

        public static RoleProperty property(UUID propertyId) {
            return new RoleProperty(propertyId, null, Set.of(), null);
        }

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
     */
    public record RoleLink(UUID perspectiveId, boolean canAdd, boolean canEdit, boolean canRemove, Set<UUID> farCategoryIds,
                            List<RoleProperty> properties, List<RoleProperty> addProperties) {
        public RoleLink {
            farCategoryIds = Set.copyOf(farCategoryIds);
            properties = List.copyOf(properties);
            addProperties = List.copyOf(addProperties);
        }

        /** A viewer's or creator's link list, which only includes it and its properties. */
        public static RoleLink of(UUID perspectiveId, Set<UUID> farCategoryIds, List<RoleProperty> properties) {
            return new RoleLink(perspectiveId, false, false, false, farCategoryIds, properties, List.of());
        }
    }

    /** A holder of a role: a user ({@code USER}) or a group ({@code USER_GROUP}). */
    public record Assignment(UUID roleId, String principalType, UUID principalId) {}
}
