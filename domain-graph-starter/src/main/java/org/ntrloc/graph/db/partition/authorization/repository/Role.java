package org.ntrloc.graph.db.partition.authorization.repository;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A role as an admin authors it (docs/ntrloc-roles-plan.md): one item type, a kind, and what it covers.
 * Grants are compiled from roles; nothing else grants anything. The kind decides what each part means.
 */
public record Role(UUID id, UUID itemTypeId, String name, String description, Kind kind, boolean canDelete,
                   Set<UUID> categoryIds, List<PropertyCover> properties, List<LinkCover> links,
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
     * A property or property group the role covers (exactly one of the two ids), with the allowed values of
     * a controlled-list property (empty: any) and a creator's pre-fill as JSON (null: none).
     */
    public record PropertyCover(UUID propertyId, UUID propertyGroupId, Set<String> allowedValues, String prefillJson) {
        public PropertyCover {
            if ((propertyId == null) == (propertyGroupId == null)) {
                throw new IllegalArgumentException("exactly one of propertyId and propertyGroupId");
            }
            allowedValues = Set.copyOf(allowedValues);
        }

        public static PropertyCover property(UUID propertyId) {
            return new PropertyCover(propertyId, null, Set.of(), null);
        }

        public static PropertyCover group(UUID propertyGroupId) {
            return new PropertyCover(null, propertyGroupId, Set.of(), null);
        }
    }

    /**
     * A link list (perspective) the role covers, with the categories the far item must carry (empty: any) and
     * the link properties covered -- what {@code properties} means depends on the kind: a viewer sees them, a
     * creator sets them on the links it creates the item with, an editor changes them on existing links (with
     * {@code canEdit}). An editor's other grants are its own: {@code canAdd} with {@code addProperties}, the
     * link properties it may set on a link it adds (required ones always, and needn't be listed), and
     * {@code canRemove}.
     */
    public record LinkCover(UUID perspectiveId, boolean canAdd, boolean canEdit, boolean canRemove, Set<UUID> farCategoryIds,
                            List<PropertyCover> properties, List<PropertyCover> addProperties) {
        public LinkCover {
            farCategoryIds = Set.copyOf(farCategoryIds);
            properties = List.copyOf(properties);
            addProperties = List.copyOf(addProperties);
        }

        /** A viewer's or creator's link list, which only covers it and its properties. */
        public static LinkCover covering(UUID perspectiveId, Set<UUID> farCategoryIds, List<PropertyCover> properties) {
            return new LinkCover(perspectiveId, false, false, false, farCategoryIds, properties, List.of());
        }
    }

    /** A holder of a role: a user ({@code USER}) or a group ({@code USER_GROUP}). */
    public record Assignment(UUID roleId, String principalType, UUID principalId) {}
}
