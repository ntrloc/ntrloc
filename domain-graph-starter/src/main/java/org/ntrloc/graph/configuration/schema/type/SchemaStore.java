/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminScalarPropertyDefinitionView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class SchemaStore {

    private static final String PARAM_PERSPECTIVE_ID = "perspectiveId";
    private static final String PARAM_ENTITY_ID = "entityId";
    private static final String COL_ENTITY_ID = "entity_id";

    public record ItemRecord(UUID id, String name, String description, UUID supertypeId, boolean abstractType, String displayLabelPattern,
                             @org.springframework.lang.Nullable UUID displayBinaryPerspectiveId) {
        public ItemRecord(UUID id, String name, String description, UUID supertypeId, boolean abstractType, String displayLabelPattern) {
            this(id, name, description, supertypeId, abstractType, displayLabelPattern, null);
        }
    }

    public record TraitRecord(UUID id, String name, String description) {}

    public record PerspectiveRecord(UUID id, UUID entityId, UUID linkId, String name, String description, Integer minCardinality, Integer maxCardinality,
                                 boolean minimumOnCreate, boolean maximumGoingForward) {}

    // A property's or a group's single parent: an item type, a trait, a link type, or another group.
    public record PropertyOwnerRef(PropertyContainerKind kind, UUID ownerId) {}

    /** The item end of an item–binary link type: on an item type or trait (entityId), accepting a binary type or trait (null: any). */
    public record BinaryLinkPerspectiveRecord(UUID id, UUID entityId, UUID linkId, String name, String description, Integer minCardinality,
                                              @org.springframework.lang.Nullable Integer maxCardinality,
                                              @org.springframework.lang.Nullable UUID acceptsId) {}

    public record GroupRecord(UUID id, String name, String description, PropertyOwnerRef parent) {}

    public record StateMachineRecord(UUID id, UUID itemDefinitionId, String name, String description, String layout) {}

    public record StateRecord(UUID id, UUID stateMachineId, String name, String description, String kind,
                           String entryProcessId, String exitProcessId) {}

    public record TransitionRecord(UUID id, UUID fromStateId, UUID toStateId, String name, String description, String processId, String guardCondition) {}

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private static final String PARAM_DESCRIPTION = "description";
    private static final String PARAM_TRAIT_ID = "traitId";
    private static final String PARAM_ITEM_ID = "itemId";
    private static final String PARAM_USAGE = "usage";
    private static final String PARAM_CARDINALITY = "cardinality";
    private static final String COL_ITEM_DEFINITION_ID = "item_definition_id";
    private static final String COL_FACETABLE = "facetable";
    private static final String PARAM_LINK_ID = "linkId";
    private static final String PARAM_REMOVAL = "removal";
    private static final String PARAM_PARENT_ITEM_ID = "parentItemId";
    private static final String PARAM_PARENT_TRAIT_ID = "parentTraitId";
    private static final String PARAM_PARENT_LINK_ID = "parentLinkId";
    private static final String PARAM_PARENT_BINARY_LINK_ID = "parentBinaryLinkId";
    private static final String PARAM_PARENT_GROUP_ID = "parentGroupId";
    private static final String COL_PARENT_ITEM_ID = "parent_item_id";
    private static final String COL_PARENT_TRAIT_ID = "parent_trait_id";
    private static final String COL_PARENT_LINK_ID = "parent_link_id";
    private static final String COL_PARENT_BINARY_LINK_ID = "parent_binary_link_id";
    private static final String COL_PARENT_GROUP_ID = "parent_group_id";

    private final JdbcClient jdbcClient;

    public SchemaStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    // --- Items ---

    public Set<ItemRecord> getAllItems() {
        return Set.copyOf(jdbcClient.sql("SELECT id, name, description, supertype_id, abstract, display_label_pattern, display_binary_perspective_id FROM schema_item WHERE removal_id IS NULL")
                .query((rs, _) -> new ItemRecord(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString(PARAM_DESCRIPTION),
                        rs.getObject("supertype_id", UUID.class),
                        rs.getBoolean("abstract"),
                        rs.getString("display_label_pattern"),
                        rs.getObject("display_binary_perspective_id", UUID.class)))
                .list());
    }

    // Locks the row until the transaction ends, so nothing else can change it between a caller's
    // check and its own writes.
    public Optional<ItemRecord> lockItem(UUID id) {
        return jdbcClient.sql("SELECT id, name, description, supertype_id, abstract, display_label_pattern, display_binary_perspective_id FROM schema_item WHERE id = :id AND removal_id IS NULL FOR UPDATE")
                .param("id", id)
                .query((rs, _) -> new ItemRecord(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString(PARAM_DESCRIPTION),
                        rs.getObject("supertype_id", UUID.class),
                        rs.getBoolean("abstract"),
                        rs.getString("display_label_pattern"),
                        rs.getObject("display_binary_perspective_id", UUID.class)))
                .optional();
    }

    // Convenience overload for the common case (no supertype, not abstract) -- keeps every
    // existing caller that predates inheritance compiling unchanged.
    public ItemRecord createItem(String name, String description) {
        return createItem(name, description, null, false, null);
    }

    public ItemRecord createItem(String name, String description, UUID supertypeId, boolean abstractType, String displayLabelPattern) {
        UUID itemId = jdbcClient.sql("""
                INSERT INTO schema_item (name, description, supertype_id, abstract, display_label_pattern)
                VALUES (:name, :description, :supertypeId, :abstractType, :displayLabelPattern) RETURNING id
                """)
                .param("name", name).param(PARAM_DESCRIPTION, description)
                .param("supertypeId", supertypeId).param("abstractType", abstractType)
                .param("displayLabelPattern", displayLabelPattern)
                .query(UUID.class).single();
        return new ItemRecord(itemId, name, description, supertypeId, abstractType, displayLabelPattern);
    }

    // Convenience overload for the common case (no supertype, not abstract) -- keeps every
    // existing caller that predates inheritance compiling unchanged.
    public void setDisplayBinary(UUID itemTypeId, @org.springframework.lang.Nullable UUID perspectiveId) {
        jdbcClient.sql("UPDATE schema_item SET display_binary_perspective_id = :perspectiveId WHERE id = :id")
                .param("id", itemTypeId).param(PARAM_PERSPECTIVE_ID, perspectiveId).update();
    }

    public void updateItem(UUID id, String name, String description) {
        updateItem(id, name, description, null, false, null);
    }

    public void updateItem(UUID id, String name, String description, UUID supertypeId, boolean abstractType, String displayLabelPattern) {
        jdbcClient.sql("""
                UPDATE schema_item SET name = :name, description = :description,
                    supertype_id = :supertypeId, abstract = :abstractType, display_label_pattern = :displayLabelPattern WHERE id = :id
                """)
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("supertypeId", supertypeId).param("abstractType", abstractType)
                .param("displayLabelPattern", displayLabelPattern)
                .update();
    }

    // Marks the item type removed (docs/ntrloc-schema-evolution-plan.md decisions 44, 48), with its properties, groups
    // and state machines; its links are the caller's (linkIdsTouching). Its roles and pipeline go with it by reference.
    public void removeItem(UUID id, UUID removal) {
        mark("schema_item", id, removal);
        markContents(COL_PARENT_ITEM_ID, id, removal);
        markStateMachines("item_definition_id = :id", id, removal);
    }

    // register_item.item_type_id has no FK cascade (deliberately -- deleting an item type must
    // never touch already-persisted instance data), so this mirrors that same "in use" boundary
    // as an explicit, friendly check rather than relying on catching the FK violation it would
    // otherwise surface.
    public boolean isItemTypeInUse(UUID itemTypeId) {
        return Boolean.TRUE.equals(jdbcClient.sql("""
                SELECT EXISTS(SELECT 1 FROM register_item WHERE item_type_id = :itemTypeId AND state = 'COMMITTED')
                """)
                .param("itemTypeId", itemTypeId)
                .query(Boolean.class).single());
    }

    // --- Traits ---

    public Set<TraitRecord> getAllTraits() {
        return Set.copyOf(jdbcClient.sql("SELECT id, name, description FROM schema_trait WHERE removal_id IS NULL")
                .query((rs, _) -> new TraitRecord(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString(PARAM_DESCRIPTION)))
                .list());
    }

    public TraitRecord createTrait(String name, String description) {
        UUID traitId = jdbcClient.sql("INSERT INTO schema_trait (name, description) VALUES (:name, :description) RETURNING id")
                .param("name", name).param(PARAM_DESCRIPTION, description)
                .query(UUID.class).single();
        return new TraitRecord(traitId, name, description);
    }

    public void updateTrait(UUID id, String name, String description) {
        jdbcClient.sql("UPDATE schema_trait SET name = :name, description = :description WHERE id = :id")
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .update();
    }

    // The trait's row, locked until the transaction ends -- see lockItem.
    public Optional<TraitRecord> lockTrait(UUID id) {
        return jdbcClient.sql("SELECT id, name, description FROM schema_trait WHERE id = :id AND removal_id IS NULL FOR UPDATE")
                .param("id", id)
                .query((rs, _) -> new TraitRecord(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString(PARAM_DESCRIPTION)))
                .optional();
    }

    public void removeTrait(UUID id, UUID removal) {
        mark("schema_trait", id, removal);
        markContents(COL_PARENT_TRAIT_ID, id, removal);
    }

    // A trait is in use once an item type implements it -- items of that type carry its members.
    // Its links don't count: the trait's deletion takes them with it (see linkIdsTouching).
    public boolean isTraitInUse(UUID traitId) {
        return Boolean.TRUE.equals(jdbcClient.sql("""
                SELECT EXISTS(SELECT 1 FROM schema_item_trait it JOIN schema_item i ON i.id = it.item_id
                              WHERE it.trait_id = :traitId AND i.removal_id IS NULL)
                """)
                .param(PARAM_TRAIT_ID, traitId)
                .query(Boolean.class).single());
    }

    public void implementTrait(UUID itemId, UUID traitId) {
        jdbcClient.sql("INSERT INTO schema_item_trait (item_id, trait_id) VALUES (:itemId, :traitId)")
                .param(PARAM_ITEM_ID, itemId).param(PARAM_TRAIT_ID, traitId).update();
    }

    public void unimplementTrait(UUID itemId, UUID traitId) {
        jdbcClient.sql("DELETE FROM schema_item_trait WHERE item_id = :itemId AND trait_id = :traitId")
                .param(PARAM_ITEM_ID, itemId).param(PARAM_TRAIT_ID, traitId).update();
    }

    public Map<UUID, List<UUID>> getTraitIdsByItem() {
        return jdbcClient.sql("SELECT it.item_id, it.trait_id FROM schema_item_trait it JOIN schema_item i ON i.id = it.item_id AND i.removal_id IS NULL")
                .query((rs, _) -> Map.entry(
                        rs.getObject("item_id", UUID.class),
                        rs.getObject("trait_id", UUID.class)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    // --- Properties and property groups ---
    //
    // Every property and every group has exactly one parent, held in parent_* columns with a CHECK
    // that exactly one is non-null -- so a row is always created *with* its parent, and a move is a
    // single UPDATE that swaps which column is set. There is no separate associate/dissociate step.

    // Binds all five parent columns, exactly one of them non-null.
    private JdbcClient.StatementSpec bindParent(JdbcClient.StatementSpec spec, PropertyOwnerRef parent) {
        return spec
                .param(PARAM_PARENT_ITEM_ID, parent.kind() == PropertyContainerKind.ITEM ? parent.ownerId() : null)
                .param(PARAM_PARENT_TRAIT_ID, parent.kind() == PropertyContainerKind.TRAIT ? parent.ownerId() : null)
                .param(PARAM_PARENT_LINK_ID, parent.kind() == PropertyContainerKind.ITEM_LINK ? parent.ownerId() : null)
                .param(PARAM_PARENT_BINARY_LINK_ID, parent.kind() == PropertyContainerKind.BINARY_LINK ? parent.ownerId() : null)
                .param(PARAM_PARENT_GROUP_ID, parent.kind() == PropertyContainerKind.GROUP ? parent.ownerId() : null);
    }

    private static String parentColumn(PropertyContainerKind kind) {
        return switch (kind) {
            case ITEM -> COL_PARENT_ITEM_ID;
            case TRAIT -> COL_PARENT_TRAIT_ID;
            case ITEM_LINK -> COL_PARENT_LINK_ID;
            case BINARY_LINK -> COL_PARENT_BINARY_LINK_ID;
            case GROUP -> COL_PARENT_GROUP_ID;
        };
    }

    private PropertyOwnerRef parentOf(ResultSet rs) throws SQLException {
        for (PropertyContainerKind kind : PropertyContainerKind.values()) {
            UUID id = rs.getObject(parentColumn(kind), UUID.class);
            if (id != null) return new PropertyOwnerRef(kind, id);
        }
        throw new IllegalStateException("Row has no parent -- violates the exactly-one-parent CHECK");
    }

    public AdminPropertyDefinitionView createProperty(PropertyOwnerRef parent, String name, String description, PropertyType type, PropertyCardinality cardinality, PropertyUsage usage, boolean facetable) {
        return bindParent(jdbcClient.sql("""
                INSERT INTO schema_property (name, description, type, cardinality, usage, facetable,
                    parent_item_id, parent_trait_id, parent_link_id, parent_binary_link_id, parent_group_id)
                VALUES (:name, :description, :type, :cardinality, :usage, :facetable,
                    :parentItemId, :parentTraitId, :parentLinkId, :parentBinaryLinkId, :parentGroupId) RETURNING *
                """), parent)
                .param("name", name).param(PARAM_DESCRIPTION, description)
                .param("type", type.name()).param(PARAM_CARDINALITY, cardinality.name()).param(PARAM_USAGE, usage.name())
                .param(COL_FACETABLE, facetable)
                .query(this::mapProperty)
                .single();
    }

    public AdminPropertyDefinitionView updateProperty(UUID id, String name, String description, PropertyCardinality cardinality, PropertyUsage usage, boolean facetable) {
        return jdbcClient.sql("UPDATE schema_property SET name = :name, description = :description, cardinality = :cardinality, usage = :usage, facetable = :facetable WHERE id = :id RETURNING *")
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .param(PARAM_CARDINALITY, cardinality.name()).param(PARAM_USAGE, usage.name())
                .param(COL_FACETABLE, facetable)
                .query(this::mapProperty)
                .single();
    }

    public void removeProperty(UUID id, UUID removal) {
        mark("schema_property", id, removal);
    }

    public Optional<AdminPropertyDefinitionView> findProperty(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_property WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query(this::mapProperty)
                .optional();
    }

    public Optional<PropertyOwnerRef> findPropertyParent(UUID propertyId) {
        return jdbcClient.sql("SELECT * FROM schema_property WHERE id = :id AND removal_id IS NULL")
                .param("id", propertyId)
                .query((rs, _) -> parentOf(rs))
                .optional();
    }

    public void moveProperty(UUID propertyId, PropertyOwnerRef newParent) {
        bindParent(jdbcClient.sql("""
                UPDATE schema_property SET parent_item_id = :parentItemId, parent_trait_id = :parentTraitId,
                    parent_link_id = :parentLinkId, parent_binary_link_id = :parentBinaryLinkId, parent_group_id = :parentGroupId WHERE id = :id
                """), newParent)
                .param("id", propertyId)
                .update();
    }

    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByItem() {
        return propertiesGroupedBy(COL_PARENT_ITEM_ID);
    }

    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByTrait() {
        return propertiesGroupedBy(COL_PARENT_TRAIT_ID);
    }

    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByLink() {
        return propertiesGroupedBy(COL_PARENT_LINK_ID);
    }

    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByBinaryLink() {
        return propertiesGroupedBy(COL_PARENT_BINARY_LINK_ID);
    }

    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByGroup() {
        return propertiesGroupedBy(COL_PARENT_GROUP_ID);
    }

    // column is one of this class's own COL_PARENT_* constants, never caller-supplied.
    private Map<UUID, List<AdminPropertyDefinitionView>> propertiesGroupedBy(String column) {
        return jdbcClient.sql("SELECT * FROM schema_property WHERE " + column + " IS NOT NULL AND removal_id IS NULL")
                .query((rs, n) -> Map.entry(rs.getObject(column, UUID.class), mapProperty(rs, n)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    public GroupRecord createGroup(PropertyOwnerRef parent, String name, String description) {
        return bindParent(jdbcClient.sql("""
                INSERT INTO schema_property_group (name, description, parent_item_id, parent_trait_id, parent_link_id, parent_binary_link_id,
                    parent_group_id)
                VALUES (:name, :description, :parentItemId, :parentTraitId, :parentLinkId, :parentBinaryLinkId, :parentGroupId) RETURNING *
                """), parent)
                .param("name", name).param(PARAM_DESCRIPTION, description)
                .query((rs, _) -> mapGroup(rs))
                .single();
    }

    public GroupRecord updateGroup(UUID id, String name, String description) {
        return jdbcClient.sql("UPDATE schema_property_group SET name = :name, description = :description WHERE id = :id RETURNING *")
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .query((rs, _) -> mapGroup(rs))
                .single();
    }

    public void removeGroup(UUID id, UUID removal) {
        mark("schema_property_group", id, removal);
    }

    public Optional<GroupRecord> findGroup(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_property_group WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query((rs, _) -> mapGroup(rs))
                .optional();
    }

    public void moveGroup(UUID groupId, PropertyOwnerRef newParent) {
        bindParent(jdbcClient.sql("""
                UPDATE schema_property_group SET parent_item_id = :parentItemId, parent_trait_id = :parentTraitId,
                    parent_link_id = :parentLinkId, parent_binary_link_id = :parentBinaryLinkId, parent_group_id = :parentGroupId WHERE id = :id
                """), newParent)
                .param("id", groupId)
                .update();
    }

    public Map<UUID, List<GroupRecord>> getGroupsByItem() {
        return groupsGroupedBy(COL_PARENT_ITEM_ID);
    }

    public Map<UUID, List<GroupRecord>> getGroupsByTrait() {
        return groupsGroupedBy(COL_PARENT_TRAIT_ID);
    }

    public Map<UUID, List<GroupRecord>> getGroupsByLink() {
        return groupsGroupedBy(COL_PARENT_LINK_ID);
    }

    public Map<UUID, List<GroupRecord>> getGroupsByBinaryLink() {
        return groupsGroupedBy(COL_PARENT_BINARY_LINK_ID);
    }

    public Map<UUID, List<GroupRecord>> getGroupsByGroup() {
        return groupsGroupedBy(COL_PARENT_GROUP_ID);
    }

    // column is one of this class's own COL_PARENT_* constants, never caller-supplied.
    private Map<UUID, List<GroupRecord>> groupsGroupedBy(String column) {
        return jdbcClient.sql("SELECT * FROM schema_property_group WHERE " + column + " IS NOT NULL AND removal_id IS NULL")
                .query((rs, _) -> Map.entry(rs.getObject(column, UUID.class), mapGroup(rs)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    // child group -> parent group, for the containment-cycle guard (only group->group edges can form
    // a cycle -- a property is always a leaf).
    public Map<UUID, UUID> getParentGroupIdByGroup() {
        return jdbcClient.sql("SELECT id, parent_group_id FROM schema_property_group WHERE parent_group_id IS NOT NULL AND removal_id IS NULL")
                .query((rs, _) -> Map.entry(
                        rs.getObject("id", UUID.class),
                        rs.getObject(COL_PARENT_GROUP_ID, UUID.class)))
                .list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public boolean isGroupEmpty(UUID groupId) {
        return !Boolean.TRUE.equals(jdbcClient.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM schema_property WHERE parent_group_id = :groupId AND removal_id IS NULL
                    UNION ALL
                    SELECT 1 FROM schema_property_group WHERE parent_group_id = :groupId AND removal_id IS NULL
                )
                """)
                .param("groupId", groupId)
                .query(Boolean.class).single());
    }

    // Names of every property and group directly under one parent -- the sibling set that must stay
    // unique. Properties and groups live in separate tables, so this cross-table check can only be
    // enforced by the application (see SchemaMutationValidation), not by a DB constraint.
    public Set<String> findChildNames(PropertyOwnerRef parent) {
        String column = parentColumn(parent.kind());
        return Set.copyOf(jdbcClient.sql(
                        "SELECT name FROM schema_property WHERE " + column + " = :parentId AND removal_id IS NULL "
                                + "UNION ALL SELECT name FROM schema_property_group WHERE " + column + " = :parentId AND removal_id IS NULL")
                .param("parentId", parent.ownerId())
                .query(String.class)
                .list());
    }

    // --- Links ---

    public Set<UUID> getAllLinkIds() {
        return Set.copyOf(jdbcClient.sql("SELECT id FROM schema_item_item_link WHERE removal_id IS NULL")
                .query((rs, _) -> rs.getObject("id", UUID.class))
                .list());
    }

    public UUID createLink() {
        return jdbcClient.sql("INSERT INTO schema_item_item_link DEFAULT VALUES RETURNING id").query(UUID.class).single();
    }

    // Every link with an end at this item type or trait. schema_item_item_link_perspective.entity_id has
    // no FK (it's polymorphic across schema_item/schema_trait), so removing the entity alone would
    // leave these links dangling.
    public List<UUID> linkIdsTouching(UUID entityId) {
        return jdbcClient.sql("SELECT DISTINCT link_definition_id FROM schema_item_item_link_perspective WHERE entity_id = :entityId AND removal_id IS NULL")
                .param(PARAM_ENTITY_ID, entityId)
                .query(UUID.class).list();
    }

    // The link type with its perspectives and link properties. Its links stay in the register, out of sight.
    public void removeLink(UUID id, UUID removal) {
        mark("schema_item_item_link", id, removal);
        jdbcClient.sql("UPDATE schema_item_item_link_perspective SET removal_id = :removal WHERE link_definition_id = :id AND removal_id IS NULL")
                .param("id", id).param(PARAM_REMOVAL, removal).update();
        markContents(COL_PARENT_LINK_ID, id, removal);
    }

    // --- Perspectives ---

    /** A perspective's link-count limits; max null for any number. */
    public record PerspectiveLimits(Integer min, @org.springframework.lang.Nullable Integer max, boolean minimumOnCreate,
                                    boolean maximumGoingForward) {}

    public PerspectiveRecord createPerspective(UUID entityId, UUID linkId, String name, String description, PerspectiveLimits limits) {
        return jdbcClient.sql("""
                INSERT INTO schema_item_item_link_perspective (entity_id, link_definition_id, name, description, minimum_cardinality, maximum_cardinality,
                    minimum_on_create, maximum_going_forward)
                VALUES (:entityId, :linkId, :name, :description, :minCardinality, :maxCardinality, :minimumOnCreate, :maximumGoingForward) RETURNING *
                """)
                .param(PARAM_ENTITY_ID, entityId).param(PARAM_LINK_ID, linkId).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("minCardinality", limits.min()).param("maxCardinality", limits.max())
                .param("minimumOnCreate", limits.minimumOnCreate()).param("maximumGoingForward", limits.maximumGoingForward())
                .query(this::mapPerspective)
                .single();
    }

    public PerspectiveRecord findPerspectiveById(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_item_item_link_perspective WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query(this::mapPerspective)
                .single();
    }

    public PerspectiveRecord updatePerspective(UUID id, String name, String description, PerspectiveLimits limits) {
        return jdbcClient.sql("""
                UPDATE schema_item_item_link_perspective SET name = :name, description = :description, minimum_cardinality = :minCardinality,
                    maximum_cardinality = :maxCardinality, minimum_on_create = :minimumOnCreate, maximum_going_forward = :maximumGoingForward
                WHERE id = :id RETURNING *
                """)
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("minCardinality", limits.min()).param("maxCardinality", limits.max())
                .param("minimumOnCreate", limits.minimumOnCreate()).param("maximumGoingForward", limits.maximumGoingForward())
                .query(this::mapPerspective)
                .single();
    }

    public Map<UUID, List<PerspectiveRecord>> getPerspectivesByEntity() {
        return jdbcClient.sql("SELECT * FROM schema_item_item_link_perspective WHERE removal_id IS NULL ORDER BY entity_id, name")
                .query((rs, n) -> Map.entry(rs.getObject(COL_ENTITY_ID, UUID.class), mapPerspective(rs, n)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    public List<PerspectiveRecord> findInversePerspectives(UUID linkId, UUID perspectiveId) {
        return jdbcClient.sql("SELECT * FROM schema_item_item_link_perspective WHERE link_definition_id = :linkId AND id != :perspectiveId AND removal_id IS NULL")
                .param(PARAM_LINK_ID, linkId).param(PARAM_PERSPECTIVE_ID, perspectiveId)
                .query(this::mapPerspective)
                .list();
    }

    // --- Item–binary links (docs/ntrloc-binary-space-plan.md §5.3) ---

    public Set<UUID> getAllBinaryLinkIds() {
        return Set.copyOf(jdbcClient.sql("SELECT id FROM schema_item_binary_link WHERE removal_id IS NULL").query(UUID.class).list());
    }

    public UUID createBinaryLink() {
        return jdbcClient.sql("INSERT INTO schema_item_binary_link DEFAULT VALUES RETURNING id").query(UUID.class).single();
    }

    public List<UUID> binaryLinkIdsTouching(UUID entityId) {
        return jdbcClient.sql("SELECT DISTINCT link_definition_id FROM schema_item_binary_link_perspective WHERE entity_id = :entityId AND removal_id IS NULL")
                .param(PARAM_ENTITY_ID, entityId).query(UUID.class).list();
    }

    public void removeBinaryLink(UUID id, UUID removal) {
        mark("schema_item_binary_link", id, removal);
        jdbcClient.sql("UPDATE schema_item_binary_link_perspective SET removal_id = :removal WHERE link_definition_id = :id AND removal_id IS NULL")
                .param("id", id).param(PARAM_REMOVAL, removal).update();
        markContents(COL_PARENT_BINARY_LINK_ID, id, removal);
    }

    public BinaryLinkPerspectiveRecord createBinaryLinkPerspective(UUID entityId, UUID linkId, String name, String description,
                                                                   Integer min, @org.springframework.lang.Nullable Integer max,
                                                                   @org.springframework.lang.Nullable UUID acceptsId) {
        return jdbcClient.sql("""
                INSERT INTO schema_item_binary_link_perspective (entity_id, link_definition_id, name, description, minimum_cardinality,
                    maximum_cardinality, accepts_id)
                VALUES (:entityId, :linkId, :name, :description, :min, :max, :acceptsId) RETURNING *
                """)
                .param(PARAM_ENTITY_ID, entityId).param(PARAM_LINK_ID, linkId).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("min", min).param("max", max).param("acceptsId", acceptsId)
                .query((rs, _) -> mapBinaryLinkPerspective(rs))
                .single();
    }

    public Optional<BinaryLinkPerspectiveRecord> findBinaryLinkPerspective(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_item_binary_link_perspective WHERE id = :id AND removal_id IS NULL")
                .param("id", id).query((rs, _) -> mapBinaryLinkPerspective(rs)).optional();
    }

    public BinaryLinkPerspectiveRecord updateBinaryLinkPerspective(UUID id, String name, String description, Integer min,
                                                                   @org.springframework.lang.Nullable Integer max,
                                                                   @org.springframework.lang.Nullable UUID acceptsId) {
        return jdbcClient.sql("""
                UPDATE schema_item_binary_link_perspective SET name = :name, description = :description, minimum_cardinality = :min,
                    maximum_cardinality = :max, accepts_id = :acceptsId
                WHERE id = :id RETURNING *
                """)
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("min", min).param("max", max).param("acceptsId", acceptsId)
                .query((rs, _) -> mapBinaryLinkPerspective(rs))
                .single();
    }

    public Map<UUID, List<BinaryLinkPerspectiveRecord>> getBinaryLinkPerspectivesByEntity() {
        return jdbcClient.sql("SELECT * FROM schema_item_binary_link_perspective WHERE removal_id IS NULL ORDER BY entity_id, name")
                .query((rs, _) -> mapBinaryLinkPerspective(rs))
                .list().stream()
                .collect(Collectors.groupingBy(BinaryLinkPerspectiveRecord::entityId, Collectors.toList()));
    }

    // What items hold through a binary link now, for a change to its limits or what it accepts that they would break.

    /** The most binaries any item holds through the perspective. */
    public int mostBinariesHeld(UUID perspectiveId) {
        return jdbcClient.sql("""
                SELECT COALESCE(max(held), 0) FROM (SELECT count(*) AS held FROM register_item_binary_link
                WHERE perspective_id = :perspectiveId AND state = 'COMMITTED' GROUP BY register_item_id) h
                """).param(PARAM_PERSPECTIVE_ID, perspectiveId).query(Integer.class).single();
    }

    /** How many items of these types hold fewer than min binaries through the perspective (null: one not created yet). */
    public long itemsHoldingFewer(Set<UUID> itemTypeIds, @org.springframework.lang.Nullable UUID perspectiveId, int min) {
        if (itemTypeIds.isEmpty() || min <= 0) return 0;
        return jdbcClient.sql("""
                SELECT count(*) FROM register_item ri
                WHERE ri.state = 'COMMITTED' AND ri.item_type_id = ANY(:types)
                  AND (SELECT count(*) FROM register_item_binary_link l
                       WHERE l.register_item_id = ri.id AND l.perspective_id = :perspectiveId::uuid AND l.state = 'COMMITTED') < :min
                """).param("types", itemTypeIds.toArray(UUID[]::new)).param(PARAM_PERSPECTIVE_ID, perspectiveId).param("min", min)
                .query(Long.class).single();
    }

    /** The binary types of the binaries held through the perspective. */
    public Set<UUID> binaryTypesHeld(UUID perspectiveId) {
        return Set.copyOf(jdbcClient.sql("""
                SELECT DISTINCT rb.binary_type_id FROM register_item_binary_link l JOIN register_binary rb ON rb.id = l.binary_id
                WHERE l.perspective_id = :perspectiveId AND l.state = 'COMMITTED'
                """).param(PARAM_PERSPECTIVE_ID, perspectiveId).query(UUID.class).list());
    }

    private static BinaryLinkPerspectiveRecord mapBinaryLinkPerspective(ResultSet rs) throws SQLException {
        return new BinaryLinkPerspectiveRecord(rs.getObject("id", UUID.class), rs.getObject(COL_ENTITY_ID, UUID.class),
                rs.getObject("link_definition_id", UUID.class), rs.getString("name"), rs.getString(PARAM_DESCRIPTION),
                rs.getInt("minimum_cardinality"), rs.getObject("maximum_cardinality", Integer.class), rs.getObject("accepts_id", UUID.class));
    }

    // --- State machines ---

    public StateMachineRecord createStateMachine(UUID itemDefinitionId, String name, String description) {
        UUID id = jdbcClient.sql("""
                INSERT INTO schema_state_machine (item_definition_id, name, description)
                VALUES (:itemDefinitionId, :name, :description) RETURNING id
                """)
                .param("itemDefinitionId", itemDefinitionId).param("name", name).param(PARAM_DESCRIPTION, description)
                .query(UUID.class).single();
        return new StateMachineRecord(id, itemDefinitionId, name, description, null);
    }

    public void updateStateMachine(UUID id, String name, String description) {
        jdbcClient.sql("UPDATE schema_state_machine SET name = :name, description = :description WHERE id = :id")
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .update();
    }

    public void setStateMachineLayout(UUID id, JsonNode layout) {
        jdbcClient.sql("UPDATE schema_state_machine SET layout = :layout::jsonb WHERE id = :id")
                .param("id", id).param("layout", layout == null || layout.isNull() ? null : layout.toString())
                .update();
    }

    public void removeStateMachine(UUID id, UUID removal) {
        markStateMachines("id = :id", id, removal);
    }

    public Map<UUID, List<StateMachineRecord>> getStateMachinesByItem() {
        return jdbcClient.sql("SELECT * FROM schema_state_machine WHERE removal_id IS NULL ORDER BY item_definition_id, name")
                .query((rs, _) -> Map.entry(rs.getObject(COL_ITEM_DEFINITION_ID, UUID.class), mapStateMachine(rs)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    // --- States ---

    public static final String STATE_KIND_NORMAL = "NORMAL";
    public static final String STATE_KIND_START = "START";
    public static final String STATE_KIND_END = "END";
    public static final String START_STATE_NAME = "__start__";
    public static final String END_STATE_NAME = "__end__";

    public StateRecord createState(UUID stateMachineId, String name, String description, String kind,
                                String entryProcessId, String exitProcessId) {
        UUID id = jdbcClient.sql("""
                INSERT INTO schema_state (state_machine_id, name, description, kind, entry_process_id, exit_process_id)
                VALUES (:stateMachineId, :name, :description, :kind, :entryProcessId, :exitProcessId) RETURNING id
                """)
                .param("stateMachineId", stateMachineId).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("kind", kind).param("entryProcessId", entryProcessId).param("exitProcessId", exitProcessId)
                .query(UUID.class).single();
        return new StateRecord(id, stateMachineId, name, description, kind, entryProcessId, exitProcessId);
    }

    // The START/END pseudostates a machine is born with -- sentinel name, no processes, undeletable.
    public StateRecord createPseudoState(UUID stateMachineId, String kind) {
        String name = STATE_KIND_START.equals(kind) ? START_STATE_NAME : END_STATE_NAME;
        return createState(stateMachineId, name, null, kind, null, null);
    }

    // Only NORMAL states are updatable through this -- name/description/entry/exit, never kind.
    public void updateState(UUID id, String name, String description, String entryProcessId, String exitProcessId) {
        jdbcClient.sql("""
                UPDATE schema_state SET name = :name, description = :description,
                    entry_process_id = :entryProcessId, exit_process_id = :exitProcessId WHERE id = :id
                """)
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("entryProcessId", entryProcessId).param("exitProcessId", exitProcessId)
                .update();
    }

    // The state with every transition into or out of it.
    public void removeState(UUID id, UUID removal) {
        mark("schema_state", id, removal);
        jdbcClient.sql("UPDATE schema_state_transition SET removal_id = :removal WHERE (from_state_id = :id OR to_state_id = :id) AND removal_id IS NULL")
                .param("id", id).param(PARAM_REMOVAL, removal).update();
    }

    public Optional<StateRecord> findState(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_state WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query((rs, _) -> mapState(rs)).optional();
    }

    public Map<UUID, List<StateRecord>> getStatesByStateMachine() {
        return jdbcClient.sql("SELECT * FROM schema_state WHERE removal_id IS NULL ORDER BY state_machine_id, name")
                .query((rs, _) -> Map.entry(rs.getObject("state_machine_id", UUID.class), mapState(rs)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    // --- Transitions ---

    public TransitionRecord createTransition(UUID fromStateId, UUID toStateId, String name, String description, String processId, String guardCondition) {
        UUID id = jdbcClient.sql("""
                INSERT INTO schema_state_transition (from_state_id, to_state_id, name, description, process_id, guard_condition)
                VALUES (:fromStateId, :toStateId, :name, :description, :processId, :guardCondition::jsonb) RETURNING id
                """)
                .param("fromStateId", fromStateId).param("toStateId", toStateId)
                .param("name", name).param(PARAM_DESCRIPTION, description)
                .param("processId", processId).param("guardCondition", guardCondition)
                .query(UUID.class).single();
        return new TransitionRecord(id, fromStateId, toStateId, name, description, processId, guardCondition);
    }

    public void updateTransition(UUID id, String name, String description, String processId, String guardCondition) {
        jdbcClient.sql("""
                UPDATE schema_state_transition SET name = :name, description = :description,
                    process_id = :processId, guard_condition = :guardCondition::jsonb WHERE id = :id
                """)
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("processId", processId).param("guardCondition", guardCondition)
                .update();
    }

    public void updateTransitionEndpoints(UUID id, UUID fromStateId, UUID toStateId) {
        jdbcClient.sql("UPDATE schema_state_transition SET from_state_id = :fromStateId, to_state_id = :toStateId WHERE id = :id")
                .param("id", id).param("fromStateId", fromStateId).param("toStateId", toStateId)
                .update();
    }

    public void removeTransition(UUID id, UUID removal) {
        mark("schema_state_transition", id, removal);
    }

    public Optional<TransitionRecord> findTransition(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_state_transition WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query((rs, _) -> mapTransition(rs)).optional();
    }

    public Map<UUID, List<TransitionRecord>> getTransitionsByFromState() {
        return jdbcClient.sql("SELECT * FROM schema_state_transition WHERE removal_id IS NULL ORDER BY from_state_id, name")
                .query((rs, _) -> Map.entry(rs.getObject("from_state_id", UUID.class), mapTransition(rs)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    // --- Removal marks (docs/ntrloc-schema-evolution-plan.md decisions 44, 48): nothing here is deleted ---

    // table is one of this class's own table names, never caller-supplied.
    private void mark(String table, UUID id, UUID removal) {
        jdbcClient.sql("UPDATE " + table + " SET removal_id = :removal WHERE id = :id AND removal_id IS NULL")
                .param("id", id).param(PARAM_REMOVAL, removal).update();
    }

    // Every property and group under the owner, at any depth. column is one of this class's COL_PARENT_* constants.
    private void markContents(String column, UUID ownerId, UUID removal) {
        jdbcClient.sql("""
                WITH RECURSIVE g(id) AS (
                    SELECT id FROM schema_property_group WHERE %s = :owner AND removal_id IS NULL
                    UNION ALL
                    SELECT c.id FROM schema_property_group c JOIN g ON c.parent_group_id = g.id WHERE c.removal_id IS NULL
                ), p AS (
                    UPDATE schema_property SET removal_id = :removal
                    WHERE removal_id IS NULL AND (%s = :owner OR parent_group_id IN (SELECT id FROM g)) RETURNING id
                )
                UPDATE schema_property_group SET removal_id = :removal WHERE id IN (SELECT id FROM g)
                """.formatted(column, column))
                .param("owner", ownerId).param(PARAM_REMOVAL, removal).update();
    }

    // The machines `which` selects, with their states and transitions. which is one of this class's own conditions.
    private void markStateMachines(String which, UUID id, UUID removal) {
        jdbcClient.sql("""
                WITH m AS (
                    UPDATE schema_state_machine SET removal_id = :removal WHERE %s AND removal_id IS NULL RETURNING id
                ), s AS (
                    UPDATE schema_state SET removal_id = :removal WHERE state_machine_id IN (SELECT id FROM m) AND removal_id IS NULL RETURNING id
                )
                UPDATE schema_state_transition SET removal_id = :removal
                WHERE removal_id IS NULL AND (from_state_id IN (SELECT id FROM s) OR to_state_id IN (SELECT id FROM s))
                """.formatted(which))
                .param("id", id).param(PARAM_REMOVAL, removal).update();
    }

    // --- Row mappers ---

    private AdminPropertyDefinitionView mapProperty(ResultSet rs, int n) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        String name = rs.getString("name");
        String description = rs.getString(PARAM_DESCRIPTION);
        PropertyType type = PropertyType.valueOf(rs.getString("type"));
        PropertyCardinality cardinality = PropertyCardinality.valueOf(rs.getString(PARAM_CARDINALITY));
        PropertyUsage usage = PropertyUsage.valueOf(rs.getString(PARAM_USAGE));
        UUID controlledListId = rs.getObject("controlled_list_id", UUID.class);
        boolean facetable = rs.getBoolean(COL_FACETABLE);

        return new AdminScalarPropertyDefinitionView(id, name, description, type, cardinality, usage, null,
                controlledListId, facetable);
    }

    private GroupRecord mapGroup(ResultSet rs) throws SQLException {
        return new GroupRecord(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString(PARAM_DESCRIPTION),
                parentOf(rs)
        );
    }

    private PerspectiveRecord mapPerspective(ResultSet rs, int n) throws SQLException {
        return new PerspectiveRecord(
                rs.getObject("id", UUID.class),
                rs.getObject(COL_ENTITY_ID, UUID.class),
                rs.getObject("link_definition_id", UUID.class),
                rs.getString("name"),
                rs.getString(PARAM_DESCRIPTION),
                rs.getInt("minimum_cardinality"),
                rs.getObject("maximum_cardinality", Integer.class),
                rs.getBoolean("minimum_on_create"),
                rs.getBoolean("maximum_going_forward")
        );
    }

    private StateMachineRecord mapStateMachine(ResultSet rs) throws SQLException {
        return new StateMachineRecord(
                rs.getObject("id", UUID.class),
                rs.getObject(COL_ITEM_DEFINITION_ID, UUID.class),
                rs.getString("name"),
                rs.getString(PARAM_DESCRIPTION),
                rs.getString("layout")
        );
    }

    private StateRecord mapState(ResultSet rs) throws SQLException {
        return new StateRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("state_machine_id", UUID.class),
                rs.getString("name"),
                rs.getString(PARAM_DESCRIPTION),
                rs.getString("kind"),
                rs.getString("entry_process_id"),
                rs.getString("exit_process_id")
        );
    }

    private TransitionRecord mapTransition(ResultSet rs) throws SQLException {
        return new TransitionRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("from_state_id", UUID.class),
                rs.getObject("to_state_id", UUID.class),
                rs.getString("name"),
                rs.getString(PARAM_DESCRIPTION),
                rs.getString("process_id"),
                rs.getString("guard_condition")
        );
    }

    public JsonNode parseGuardCondition(String json) {
        if (json == null) return null;
        try {
            return MAPPER.readTree(json);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to parse guard condition JSON: " + json, e);
        }
    }

    public JsonNode parseLayout(String json) {
        if (json == null) return null;
        try {
            return MAPPER.readTree(json);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to parse layout JSON: " + json, e);
        }
    }

    public String serializeGuardCondition(JsonNode node) {
        // A JSON null (NullNode, e.g. from a REST payload's "guardCondition": null) is "no guard",
        // same as a Java null -- store real SQL NULL, not the string "null".
        if (node == null || node.isNull()) return null;
        return node.toString();
    }
}
