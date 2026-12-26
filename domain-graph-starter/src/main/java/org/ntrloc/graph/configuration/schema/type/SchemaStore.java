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

/**
 * Schema storage: the schema tables, read and written with no checks (SchemaMutationValidation checks before writing).
 */
@Component
public class SchemaStore {

    private static final String PARAM_PERSPECTIVE_ID = "perspectiveId";
    private static final String PARAM_ENTITY_ID = "entityId";
    private static final String COL_ENTITY_ID = "entity_id";

    /**
     * An item type.
     *
     * @param id its id
     * @param name its name
     * @param description its description
     * @param supertypeId its supertype
     * @param abstractType whether it is abstract
     * @param displayLabelPattern its display label pattern
     * @param displayBinaryPerspectiveId its display binary link
     */
    public record ItemRecord(UUID id, String name, String description, UUID supertypeId, boolean abstractType, String displayLabelPattern,
                             @org.springframework.lang.Nullable UUID displayBinaryPerspectiveId) {
        /**
         * An item type with no display binary.
         *
         * @param id its id
         * @param name its name
         * @param description its description
         * @param supertypeId its supertype
         * @param abstractType whether it is abstract
         * @param displayLabelPattern its display label pattern
         */
        public ItemRecord(UUID id, String name, String description, UUID supertypeId, boolean abstractType, String displayLabelPattern) {
            this(id, name, description, supertypeId, abstractType, displayLabelPattern, null);
        }
    }

    /**
     * A trait.
     *
     * @param id its id
     * @param name its name
     * @param description its description
     */
    public record TraitRecord(UUID id, String name, String description) {}

    /**
     * A perspective on an item link type.
     *
     * @param id its id
     * @param entityId the item type or trait it is on
     * @param linkId its link type
     * @param name what this side calls the link
     * @param description its description
     * @param minCardinality how many links an item must have through it
     * @param maxCardinality how many it may have
     * @param minimumOnCreate whether the minimum applies only to new items
     * @param maximumGoingForward whether the maximum only stops links being added
     */
    public record PerspectiveRecord(UUID id, UUID entityId, UUID linkId, String name, String description, Integer minCardinality, Integer maxCardinality,
                                 boolean minimumOnCreate, boolean maximumGoingForward) {}

    /**
     * A property's or a group's single parent: an item type, a trait, a link type, or another group.
     *
     * @param kind what kind of parent
     * @param ownerId the parent
     */
    public record PropertyOwnerRef(PropertyContainerKind kind, UUID ownerId) {}

    /**
     * The item end of an item–binary link type: on an item type or trait (entityId), accepting a binary type or trait (null: any).
     *
     * @param id its id
     * @param entityId the item type or trait it is on
     * @param linkId its link type
     * @param name its name
     * @param description its description
     * @param minCardinality how many binaries an item must hold through it
     * @param maxCardinality how many it may hold
     * @param acceptsId the binary type or trait it accepts; null for any
     */
    public record BinaryLinkPerspectiveRecord(UUID id, UUID entityId, UUID linkId, String name, String description, Integer minCardinality,
                                              @org.springframework.lang.Nullable Integer maxCardinality,
                                              @org.springframework.lang.Nullable UUID acceptsId) {}

    /**
     * A property group.
     *
     * @param id its id
     * @param name its name
     * @param description its description
     * @param parent its parent
     */
    public record GroupRecord(UUID id, String name, String description, PropertyOwnerRef parent) {}

    /**
     * A state machine.
     *
     * @param id its id
     * @param itemDefinitionId the item type
     * @param name its name
     * @param description its description
     * @param layout how its diagram is drawn, as JSON
     */
    public record StateMachineRecord(UUID id, UUID itemDefinitionId, String name, String description, String layout) {}

    /**
     * A state.
     *
     * @param id its id
     * @param stateMachineId its state machine
     * @param name its name
     * @param description its description
     * @param kind NORMAL, START or END
     * @param entryProcessId the process run on entering it
     * @param exitProcessId the process run on leaving it
     */
    public record StateRecord(UUID id, UUID stateMachineId, String name, String description, String kind,
                           String entryProcessId, String exitProcessId) {}

    /**
     * A transition.
     *
     * @param id its id
     * @param fromStateId the state it leaves
     * @param toStateId the state it enters
     * @param name its name
     * @param description its description
     * @param processId the process run on taking it
     * @param guardCondition the condition that must hold to take it, as JSON
     */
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

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public SchemaStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    // --- Items ---

    /**
     * Every item type not removed.
     *
     * @return the item types
     */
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

    /**
     * Locks the row until the transaction ends, so nothing else can change it between a caller's check and its own
     * writes.
     *
     * @param id the item type
     * @return the item type, or empty
     */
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

    /**
     * Convenience overload for the common case (no supertype, not abstract) -- keeps every existing caller that
     * predates inheritance compiling unchanged.
     *
     * @param name its name
     * @param description its description
     * @return the item type
     */
    public ItemRecord createItem(String name, String description) {
        return createItem(name, description, null, false, null);
    }

    /**
     * Creates an item type.
     *
     * @param name its name
     * @param description its description
     * @param supertypeId its supertype
     * @param abstractType whether it is abstract
     * @param displayLabelPattern its display label pattern
     * @return the item type
     */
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

    /**
     * Sets an item type's display binary link.
     *
     * @param itemTypeId the item type
     * @param perspectiveId the binary link perspective; null for none
     */
    public void setDisplayBinary(UUID itemTypeId, @org.springframework.lang.Nullable UUID perspectiveId) {
        jdbcClient.sql("UPDATE schema_item SET display_binary_perspective_id = :perspectiveId WHERE id = :id")
                .param("id", itemTypeId).param(PARAM_PERSPECTIVE_ID, perspectiveId).update();
    }

    /**
     * Updates an item type's name and description, with no supertype, not abstract, and no display label pattern.
     *
     * @param id the item type
     * @param name its name
     * @param description its description
     */
    public void updateItem(UUID id, String name, String description) {
        updateItem(id, name, description, null, false, null);
    }

    /**
     * Updates an item type.
     *
     * @param id the item type
     * @param name its name
     * @param description its description
     * @param supertypeId its supertype
     * @param abstractType whether it is abstract
     * @param displayLabelPattern its display label pattern
     */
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

    /**
     * Marks the item type removed, with its properties, groups and state machines; its links are the caller's
     * (linkIdsTouching). Its roles and pipeline go with it by reference.
     *
     * @param id the item type
     * @param removal the removal
     */
    public void removeItem(UUID id, UUID removal) {
        mark("schema_item", id, removal);
        markContents(COL_PARENT_ITEM_ID, id, removal);
        markStateMachines("item_definition_id = :id", id, removal);
    }

    /**
     * Whether any item of the type exists: a removal must not touch stored items, so it's checked here rather than left
     * to a foreign key.
     *
     * @param itemTypeId the item type
     * @return whether one does
     */
    public boolean isItemTypeInUse(UUID itemTypeId) {
        return Boolean.TRUE.equals(jdbcClient.sql("""
                SELECT EXISTS(SELECT 1 FROM register_item WHERE item_type_id = :itemTypeId AND state = 'COMMITTED')
                """)
                .param("itemTypeId", itemTypeId)
                .query(Boolean.class).single());
    }

    // --- Traits ---

    /**
     * Every trait not removed.
     *
     * @return the traits
     */
    public Set<TraitRecord> getAllTraits() {
        return Set.copyOf(jdbcClient.sql("SELECT id, name, description FROM schema_trait WHERE removal_id IS NULL")
                .query((rs, _) -> new TraitRecord(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString(PARAM_DESCRIPTION)))
                .list());
    }

    /**
     * Creates a trait.
     *
     * @param name its name
     * @param description its description
     * @return the trait
     */
    public TraitRecord createTrait(String name, String description) {
        UUID traitId = jdbcClient.sql("INSERT INTO schema_trait (name, description) VALUES (:name, :description) RETURNING id")
                .param("name", name).param(PARAM_DESCRIPTION, description)
                .query(UUID.class).single();
        return new TraitRecord(traitId, name, description);
    }

    /**
     * Updates a trait.
     *
     * @param id the trait
     * @param name its name
     * @param description its description
     */
    public void updateTrait(UUID id, String name, String description) {
        jdbcClient.sql("UPDATE schema_trait SET name = :name, description = :description WHERE id = :id")
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .update();
    }

    /**
     * The trait's row, locked until the transaction ends -- see lockItem.
     *
     * @param id the trait
     * @return the trait, or empty
     */
    public Optional<TraitRecord> lockTrait(UUID id) {
        return jdbcClient.sql("SELECT id, name, description FROM schema_trait WHERE id = :id AND removal_id IS NULL FOR UPDATE")
                .param("id", id)
                .query((rs, _) -> new TraitRecord(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString(PARAM_DESCRIPTION)))
                .optional();
    }

    /**
     * Marks a trait removed, with its properties and groups.
     *
     * @param id the trait
     * @param removal the removal
     */
    public void removeTrait(UUID id, UUID removal) {
        mark("schema_trait", id, removal);
        markContents(COL_PARENT_TRAIT_ID, id, removal);
    }

    /**
     * A trait is in use once an item type implements it -- items of that type carry its members. Its links don't count:
     * the trait's deletion takes them with it (see linkIdsTouching).
     *
     * @param traitId the trait
     * @return whether it is
     */
    public boolean isTraitInUse(UUID traitId) {
        return Boolean.TRUE.equals(jdbcClient.sql("""
                SELECT EXISTS(SELECT 1 FROM schema_item_trait it JOIN schema_item i ON i.id = it.item_id
                              WHERE it.trait_id = :traitId AND i.removal_id IS NULL)
                """)
                .param(PARAM_TRAIT_ID, traitId)
                .query(Boolean.class).single());
    }

    /**
     * Has an item type implement a trait.
     *
     * @param itemId the item type
     * @param traitId the trait
     */
    public void implementTrait(UUID itemId, UUID traitId) {
        jdbcClient.sql("INSERT INTO schema_item_trait (item_id, trait_id) VALUES (:itemId, :traitId)")
                .param(PARAM_ITEM_ID, itemId).param(PARAM_TRAIT_ID, traitId).update();
    }

    /**
     * Has an item type no longer implement a trait.
     *
     * @param itemId the item type
     * @param traitId the trait
     */
    public void unimplementTrait(UUID itemId, UUID traitId) {
        jdbcClient.sql("DELETE FROM schema_item_trait WHERE item_id = :itemId AND trait_id = :traitId")
                .param(PARAM_ITEM_ID, itemId).param(PARAM_TRAIT_ID, traitId).update();
    }

    /**
     * Each item type's traits.
     *
     * @return the traits' ids, by item type
     */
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
    // Each has exactly one parent, in parent_* columns of which exactly one is set; a move is one UPDATE.

    /** Binds all five parent columns, exactly one of them non-null. */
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

    /**
     * Creates a property.
     *
     * @param parent its owner
     * @param name its name
     * @param description its description
     * @param type its type
     * @param cardinality its cardinality
     * @param usage its usage
     * @param facetable whether an admin made it facetable
     * @return the property
     */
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

    /**
     * Updates a property.
     *
     * @param id the property
     * @param name its name
     * @param description its description
     * @param cardinality its cardinality
     * @param usage its usage
     * @param facetable whether an admin made it facetable
     * @return the property
     */
    public AdminPropertyDefinitionView updateProperty(UUID id, String name, String description, PropertyCardinality cardinality, PropertyUsage usage, boolean facetable) {
        return jdbcClient.sql("UPDATE schema_property SET name = :name, description = :description, cardinality = :cardinality, usage = :usage, facetable = :facetable WHERE id = :id RETURNING *")
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .param(PARAM_CARDINALITY, cardinality.name()).param(PARAM_USAGE, usage.name())
                .param(COL_FACETABLE, facetable)
                .query(this::mapProperty)
                .single();
    }

    /**
     * Marks a property removed.
     *
     * @param id the property
     * @param removal the removal
     */
    public void removeProperty(UUID id, UUID removal) {
        mark("schema_property", id, removal);
    }

    /**
     * A property.
     *
     * @param id the property
     * @return the property, or empty
     */
    public Optional<AdminPropertyDefinitionView> findProperty(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_property WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query(this::mapProperty)
                .optional();
    }

    /**
     * A property's owner.
     *
     * @param propertyId the property
     * @return the owner, or empty
     */
    public Optional<PropertyOwnerRef> findPropertyParent(UUID propertyId) {
        return jdbcClient.sql("SELECT * FROM schema_property WHERE id = :id AND removal_id IS NULL")
                .param("id", propertyId)
                .query((rs, _) -> parentOf(rs))
                .optional();
    }

    /**
     * Moves a property to another owner.
     *
     * @param propertyId the property
     * @param newParent its new parent
     */
    public void moveProperty(UUID propertyId, PropertyOwnerRef newParent) {
        bindParent(jdbcClient.sql("""
                UPDATE schema_property SET parent_item_id = :parentItemId, parent_trait_id = :parentTraitId,
                    parent_link_id = :parentLinkId, parent_binary_link_id = :parentBinaryLinkId, parent_group_id = :parentGroupId WHERE id = :id
                """), newParent)
                .param("id", propertyId)
                .update();
    }

    /**
     * Each item type's own properties.
     *
     * @return the properties, by item type
     */
    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByItem() {
        return propertiesGroupedBy(COL_PARENT_ITEM_ID);
    }

    /**
     * Each trait's own properties.
     *
     * @return the properties, by trait
     */
    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByTrait() {
        return propertiesGroupedBy(COL_PARENT_TRAIT_ID);
    }

    /**
     * Each item link type's properties.
     *
     * @return the properties, by link type
     */
    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByLink() {
        return propertiesGroupedBy(COL_PARENT_LINK_ID);
    }

    /**
     * Each item–binary link type's properties.
     *
     * @return the properties, by link type
     */
    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByBinaryLink() {
        return propertiesGroupedBy(COL_PARENT_BINARY_LINK_ID);
    }

    /**
     * Each group's properties.
     *
     * @return the properties, by group
     */
    public Map<UUID, List<AdminPropertyDefinitionView>> getPropertiesByGroup() {
        return propertiesGroupedBy(COL_PARENT_GROUP_ID);
    }

    /** column is one of this class's own COL_PARENT_* constants, never caller-supplied. */
    private Map<UUID, List<AdminPropertyDefinitionView>> propertiesGroupedBy(String column) {
        return jdbcClient.sql("SELECT * FROM schema_property WHERE " + column + " IS NOT NULL AND removal_id IS NULL")
                .query((rs, n) -> Map.entry(rs.getObject(column, UUID.class), mapProperty(rs, n)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    /**
     * Creates a property group.
     *
     * @param parent its parent
     * @param name its name
     * @param description its description
     * @return the group
     */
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

    /**
     * Updates a property group.
     *
     * @param id the group
     * @param name its name
     * @param description its description
     * @return the group
     */
    public GroupRecord updateGroup(UUID id, String name, String description) {
        return jdbcClient.sql("UPDATE schema_property_group SET name = :name, description = :description WHERE id = :id RETURNING *")
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .query((rs, _) -> mapGroup(rs))
                .single();
    }

    /**
     * Marks a property group removed.
     *
     * @param id the group
     * @param removal the removal
     */
    public void removeGroup(UUID id, UUID removal) {
        mark("schema_property_group", id, removal);
    }

    /**
     * A property group.
     *
     * @param id the group
     * @return the group, or empty
     */
    public Optional<GroupRecord> findGroup(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_property_group WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query((rs, _) -> mapGroup(rs))
                .optional();
    }

    /**
     * Moves a property group to another parent.
     *
     * @param groupId the group
     * @param newParent its new parent
     */
    public void moveGroup(UUID groupId, PropertyOwnerRef newParent) {
        bindParent(jdbcClient.sql("""
                UPDATE schema_property_group SET parent_item_id = :parentItemId, parent_trait_id = :parentTraitId,
                    parent_link_id = :parentLinkId, parent_binary_link_id = :parentBinaryLinkId, parent_group_id = :parentGroupId WHERE id = :id
                """), newParent)
                .param("id", groupId)
                .update();
    }

    /**
     * Each item type's own groups.
     *
     * @return the groups, by item type
     */
    public Map<UUID, List<GroupRecord>> getGroupsByItem() {
        return groupsGroupedBy(COL_PARENT_ITEM_ID);
    }

    /**
     * Each trait's own groups.
     *
     * @return the groups, by trait
     */
    public Map<UUID, List<GroupRecord>> getGroupsByTrait() {
        return groupsGroupedBy(COL_PARENT_TRAIT_ID);
    }

    /**
     * Each item link type's groups.
     *
     * @return the groups, by link type
     */
    public Map<UUID, List<GroupRecord>> getGroupsByLink() {
        return groupsGroupedBy(COL_PARENT_LINK_ID);
    }

    /**
     * Each item–binary link type's groups.
     *
     * @return the groups, by link type
     */
    public Map<UUID, List<GroupRecord>> getGroupsByBinaryLink() {
        return groupsGroupedBy(COL_PARENT_BINARY_LINK_ID);
    }

    /**
     * Each group's groups.
     *
     * @return the groups, by parent group
     */
    public Map<UUID, List<GroupRecord>> getGroupsByGroup() {
        return groupsGroupedBy(COL_PARENT_GROUP_ID);
    }

    /** column is one of this class's own COL_PARENT_* constants, never caller-supplied. */
    private Map<UUID, List<GroupRecord>> groupsGroupedBy(String column) {
        return jdbcClient.sql("SELECT * FROM schema_property_group WHERE " + column + " IS NOT NULL AND removal_id IS NULL")
                .query((rs, _) -> Map.entry(rs.getObject(column, UUID.class), mapGroup(rs)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    /**
     * child group -> parent group, for the containment-cycle guard (only group->group edges can form a cycle -- a
     * property is always a leaf).
     *
     * @return the parent, by child group
     */
    public Map<UUID, UUID> getParentGroupIdByGroup() {
        return jdbcClient.sql("SELECT id, parent_group_id FROM schema_property_group WHERE parent_group_id IS NOT NULL AND removal_id IS NULL")
                .query((rs, _) -> Map.entry(
                        rs.getObject("id", UUID.class),
                        rs.getObject(COL_PARENT_GROUP_ID, UUID.class)))
                .list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * Whether a group holds no property and no group.
     *
     * @param groupId the group
     * @return whether it's empty
     */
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

    /**
     * Names of every property and group directly under one parent -- the sibling set that must stay unique. Properties
     * and groups live in separate tables, so this cross-table check can only be enforced by the application (see
     * SchemaMutationValidation), not by a DB constraint.
     *
     * @param parent its parent
     * @return the names
     */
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

    /**
     * Every item link type not removed.
     *
     * @return the link types' ids
     */
    public Set<UUID> getAllLinkIds() {
        return Set.copyOf(jdbcClient.sql("SELECT id FROM schema_item_item_link WHERE removal_id IS NULL")
                .query((rs, _) -> rs.getObject("id", UUID.class))
                .list());
    }

    /**
     * Creates an item link type.
     *
     * @return its id
     */
    public UUID createLink() {
        return jdbcClient.sql("INSERT INTO schema_item_item_link DEFAULT VALUES RETURNING id").query(UUID.class).single();
    }

    /**
     * Every link with an end at this item type or trait. schema_item_item_link_perspective.entity_id has no FK (it's
     * polymorphic across schema_item/schema_trait), so removing the entity alone would leave these links dangling.
     *
     * @param entityId the item type or trait it is on
     * @return the link types' ids
     */
    public List<UUID> linkIdsTouching(UUID entityId) {
        return jdbcClient.sql("SELECT DISTINCT link_definition_id FROM schema_item_item_link_perspective WHERE entity_id = :entityId AND removal_id IS NULL")
                .param(PARAM_ENTITY_ID, entityId)
                .query(UUID.class).list();
    }

    /**
     * The link type with its perspectives and link properties. Its links stay in the register, out of sight.
     *
     * @param id the link type
     * @param removal the removal
     */
    public void removeLink(UUID id, UUID removal) {
        mark("schema_item_item_link", id, removal);
        jdbcClient.sql("UPDATE schema_item_item_link_perspective SET removal_id = :removal WHERE link_definition_id = :id AND removal_id IS NULL")
                .param("id", id).param(PARAM_REMOVAL, removal).update();
        markContents(COL_PARENT_LINK_ID, id, removal);
    }

    // --- Perspectives ---

    /**
     * A perspective's link-count limits; max null for any number.
     *
     * @param min the minimum
     * @param max the maximum; null for any number
     * @param minimumOnCreate whether the minimum applies only to new items
     * @param maximumGoingForward whether the maximum only stops links being added
     */
    public record PerspectiveLimits(Integer min, @org.springframework.lang.Nullable Integer max, boolean minimumOnCreate,
                                    boolean maximumGoingForward) {}

    /**
     * Creates a perspective.
     *
     * @param entityId the item type or trait it is on
     * @param linkId its link type
     * @param name what this side calls the link
     * @param description its description
     * @param limits its link-count limits
     * @return the perspective
     */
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

    /**
     * A perspective.
     *
     * @param id the perspective
     * @return the perspective, or null
     */
    public PerspectiveRecord findPerspectiveById(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_item_item_link_perspective WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query(this::mapPerspective)
                .single();
    }

    /**
     * Updates a perspective.
     *
     * @param id the perspective
     * @param name what this side calls the link
     * @param description its description
     * @param limits its link-count limits
     * @return the perspective
     */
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

    /**
     * Each item type's and trait's perspectives, by name.
     *
     * @return the perspectives, by item type or trait
     */
    public Map<UUID, List<PerspectiveRecord>> getPerspectivesByEntity() {
        return jdbcClient.sql("SELECT * FROM schema_item_item_link_perspective WHERE removal_id IS NULL ORDER BY entity_id, name")
                .query((rs, n) -> Map.entry(rs.getObject(COL_ENTITY_ID, UUID.class), mapPerspective(rs, n)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    /**
     * The other perspectives of a link type.
     *
     * @param linkId its link type
     * @param perspectiveId the one to leave out
     * @return the perspectives
     */
    public List<PerspectiveRecord> findInversePerspectives(UUID linkId, UUID perspectiveId) {
        return jdbcClient.sql("SELECT * FROM schema_item_item_link_perspective WHERE link_definition_id = :linkId AND id != :perspectiveId AND removal_id IS NULL")
                .param(PARAM_LINK_ID, linkId).param(PARAM_PERSPECTIVE_ID, perspectiveId)
                .query(this::mapPerspective)
                .list();
    }

    // --- Item–binary links ---

    /**
     * Every item–binary link type not removed.
     *
     * @return the link types' ids
     */
    public Set<UUID> getAllBinaryLinkIds() {
        return Set.copyOf(jdbcClient.sql("SELECT id FROM schema_item_binary_link WHERE removal_id IS NULL").query(UUID.class).list());
    }

    /**
     * Creates an item–binary link type.
     *
     * @return its id
     */
    public UUID createBinaryLink() {
        return jdbcClient.sql("INSERT INTO schema_item_binary_link DEFAULT VALUES RETURNING id").query(UUID.class).single();
    }

    /**
     * Every item–binary link type with its end at this item type or trait.
     *
     * @param entityId the item type or trait it is on
     * @return the link types' ids
     */
    public List<UUID> binaryLinkIdsTouching(UUID entityId) {
        return jdbcClient.sql("SELECT DISTINCT link_definition_id FROM schema_item_binary_link_perspective WHERE entity_id = :entityId AND removal_id IS NULL")
                .param(PARAM_ENTITY_ID, entityId).query(UUID.class).list();
    }

    /**
     * Marks an item–binary link type removed, with its perspective and properties.
     *
     * @param id the link type
     * @param removal the removal
     */
    public void removeBinaryLink(UUID id, UUID removal) {
        mark("schema_item_binary_link", id, removal);
        jdbcClient.sql("UPDATE schema_item_binary_link_perspective SET removal_id = :removal WHERE link_definition_id = :id AND removal_id IS NULL")
                .param("id", id).param(PARAM_REMOVAL, removal).update();
        markContents(COL_PARENT_BINARY_LINK_ID, id, removal);
    }

    /**
     * Creates an item–binary link perspective.
     *
     * @param entityId the item type or trait it is on
     * @param linkId its link type
     * @param name its name
     * @param description its description
     * @param min how many binaries an item must hold through it
     * @param max how many it may hold; null for any number
     * @param acceptsId the binary type or trait it accepts; null for any
     * @return the perspective
     */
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

    /**
     * An item–binary link perspective.
     *
     * @param id the perspective
     * @return the perspective, or empty
     */
    public Optional<BinaryLinkPerspectiveRecord> findBinaryLinkPerspective(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_item_binary_link_perspective WHERE id = :id AND removal_id IS NULL")
                .param("id", id).query((rs, _) -> mapBinaryLinkPerspective(rs)).optional();
    }

    /**
     * Updates an item–binary link perspective.
     *
     * @param id the perspective
     * @param name its name
     * @param description its description
     * @param min how many binaries an item must hold through it
     * @param max how many it may hold; null for any number
     * @param acceptsId the binary type or trait it accepts; null for any
     * @return the perspective
     */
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

    /**
     * Each item type's and trait's item–binary link perspectives, by name.
     *
     * @return the perspectives, by item type or trait
     */
    public Map<UUID, List<BinaryLinkPerspectiveRecord>> getBinaryLinkPerspectivesByEntity() {
        return jdbcClient.sql("SELECT * FROM schema_item_binary_link_perspective WHERE removal_id IS NULL ORDER BY entity_id, name")
                .query((rs, _) -> mapBinaryLinkPerspective(rs))
                .list().stream()
                .collect(Collectors.groupingBy(BinaryLinkPerspectiveRecord::entityId, Collectors.toList()));
    }

    // What items hold through a binary link now, for a change to its limits or what it accepts that they would break.

    /**
     * The most binaries any item holds through the perspective.
     *
     * @param perspectiveId the perspective
     * @return how many
     */
    public int mostBinariesHeld(UUID perspectiveId) {
        return jdbcClient.sql("""
                SELECT COALESCE(max(held), 0) FROM (SELECT count(*) AS held FROM register_item_binary_link
                WHERE perspective_id = :perspectiveId AND state = 'COMMITTED' GROUP BY register_item_id) h
                """).param(PARAM_PERSPECTIVE_ID, perspectiveId).query(Integer.class).single();
    }

    /**
     * How many items of these types hold fewer than min binaries through the perspective (null: one not created yet).
     *
     * @param itemTypeIds the item types
     * @param perspectiveId the perspective; null for one not created yet
     * @param min the minimum
     * @return how many
     */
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

    /**
     * The binary types of the binaries held through the perspective.
     *
     * @param perspectiveId the perspective
     * @return the binary types' ids
     */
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

    /**
     * Creates a state machine.
     *
     * @param itemDefinitionId the item type
     * @param name its name
     * @param description its description
     * @return the state machine
     */
    public StateMachineRecord createStateMachine(UUID itemDefinitionId, String name, String description) {
        UUID id = jdbcClient.sql("""
                INSERT INTO schema_state_machine (item_definition_id, name, description)
                VALUES (:itemDefinitionId, :name, :description) RETURNING id
                """)
                .param("itemDefinitionId", itemDefinitionId).param("name", name).param(PARAM_DESCRIPTION, description)
                .query(UUID.class).single();
        return new StateMachineRecord(id, itemDefinitionId, name, description, null);
    }

    /**
     * Updates a state machine.
     *
     * @param id the state machine
     * @param name its name
     * @param description its description
     */
    public void updateStateMachine(UUID id, String name, String description) {
        jdbcClient.sql("UPDATE schema_state_machine SET name = :name, description = :description WHERE id = :id")
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .update();
    }

    /**
     * Sets how a state machine's diagram is drawn.
     *
     * @param id the state machine
     * @param layout how its diagram is drawn
     */
    public void setStateMachineLayout(UUID id, JsonNode layout) {
        jdbcClient.sql("UPDATE schema_state_machine SET layout = :layout::jsonb WHERE id = :id")
                .param("id", id).param("layout", layout == null || layout.isNull() ? null : layout.toString())
                .update();
    }

    /**
     * Marks a state machine removed, with its states and transitions.
     *
     * @param id the state machine
     * @param removal the removal
     */
    public void removeStateMachine(UUID id, UUID removal) {
        markStateMachines("id = :id", id, removal);
    }

    /**
     * Each item type's state machines, by name.
     *
     * @return the state machines, by item type
     */
    public Map<UUID, List<StateMachineRecord>> getStateMachinesByItem() {
        return jdbcClient.sql("SELECT * FROM schema_state_machine WHERE removal_id IS NULL ORDER BY item_definition_id, name")
                .query((rs, _) -> Map.entry(rs.getObject(COL_ITEM_DEFINITION_ID, UUID.class), mapStateMachine(rs)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    // --- States ---

    /** A state's kind: an ordinary state. */
    public static final String STATE_KIND_NORMAL = "NORMAL";
    /** A state's kind: where a machine starts. */
    public static final String STATE_KIND_START = "START";
    /** A state's kind: where a machine ends. */
    public static final String STATE_KIND_END = "END";
    /** The START pseudostate's name. */
    public static final String START_STATE_NAME = "__start__";
    /** The END pseudostate's name. */
    public static final String END_STATE_NAME = "__end__";

    /**
     * Creates a state.
     *
     * @param stateMachineId its state machine
     * @param name its name
     * @param description its description
     * @param kind NORMAL, START or END
     * @param entryProcessId the process run on entering it
     * @param exitProcessId the process run on leaving it
     * @return the state
     */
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

    /**
     * The START/END pseudostates a machine is born with -- sentinel name, no processes, undeletable.
     *
     * @param stateMachineId its state machine
     * @param kind START or END
     * @return the state
     */
    public StateRecord createPseudoState(UUID stateMachineId, String kind) {
        String name = STATE_KIND_START.equals(kind) ? START_STATE_NAME : END_STATE_NAME;
        return createState(stateMachineId, name, null, kind, null, null);
    }

    /**
     * Only NORMAL states are updatable through this -- name/description/entry/exit, never kind.
     *
     * @param id the state
     * @param name its name
     * @param description its description
     * @param entryProcessId the process run on entering it
     * @param exitProcessId the process run on leaving it
     */
    public void updateState(UUID id, String name, String description, String entryProcessId, String exitProcessId) {
        jdbcClient.sql("""
                UPDATE schema_state SET name = :name, description = :description,
                    entry_process_id = :entryProcessId, exit_process_id = :exitProcessId WHERE id = :id
                """)
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("entryProcessId", entryProcessId).param("exitProcessId", exitProcessId)
                .update();
    }

    /**
     * The state with every transition into or out of it.
     *
     * @param id the state
     * @param removal the removal
     */
    public void removeState(UUID id, UUID removal) {
        mark("schema_state", id, removal);
        jdbcClient.sql("UPDATE schema_state_transition SET removal_id = :removal WHERE (from_state_id = :id OR to_state_id = :id) AND removal_id IS NULL")
                .param("id", id).param(PARAM_REMOVAL, removal).update();
    }

    /**
     * A state.
     *
     * @param id the state
     * @return the state, or empty
     */
    public Optional<StateRecord> findState(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_state WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query((rs, _) -> mapState(rs)).optional();
    }

    /**
     * Each state machine's states, by name.
     *
     * @return the states, by state machine
     */
    public Map<UUID, List<StateRecord>> getStatesByStateMachine() {
        return jdbcClient.sql("SELECT * FROM schema_state WHERE removal_id IS NULL ORDER BY state_machine_id, name")
                .query((rs, _) -> Map.entry(rs.getObject("state_machine_id", UUID.class), mapState(rs)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    // --- Transitions ---

    /**
     * Creates a transition.
     *
     * @param fromStateId the state it leaves
     * @param toStateId the state it enters
     * @param name its name
     * @param description its description
     * @param processId the process run on taking it
     * @param guardCondition the condition that must hold to take it, as JSON
     * @return the transition
     */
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

    /**
     * Updates a transition.
     *
     * @param id the transition
     * @param name its name
     * @param description its description
     * @param processId the process run on taking it
     * @param guardCondition the condition that must hold to take it, as JSON
     */
    public void updateTransition(UUID id, String name, String description, String processId, String guardCondition) {
        jdbcClient.sql("""
                UPDATE schema_state_transition SET name = :name, description = :description,
                    process_id = :processId, guard_condition = :guardCondition::jsonb WHERE id = :id
                """)
                .param("id", id).param("name", name).param(PARAM_DESCRIPTION, description)
                .param("processId", processId).param("guardCondition", guardCondition)
                .update();
    }

    /**
     * Moves a transition between states.
     *
     * @param id the transition
     * @param fromStateId the state it leaves
     * @param toStateId the state it enters
     */
    public void updateTransitionEndpoints(UUID id, UUID fromStateId, UUID toStateId) {
        jdbcClient.sql("UPDATE schema_state_transition SET from_state_id = :fromStateId, to_state_id = :toStateId WHERE id = :id")
                .param("id", id).param("fromStateId", fromStateId).param("toStateId", toStateId)
                .update();
    }

    /**
     * Marks a transition removed.
     *
     * @param id the transition
     * @param removal the removal
     */
    public void removeTransition(UUID id, UUID removal) {
        mark("schema_state_transition", id, removal);
    }

    /**
     * A transition.
     *
     * @param id the transition
     * @return the transition, or empty
     */
    public Optional<TransitionRecord> findTransition(UUID id) {
        return jdbcClient.sql("SELECT * FROM schema_state_transition WHERE id = :id AND removal_id IS NULL")
                .param("id", id)
                .query((rs, _) -> mapTransition(rs)).optional();
    }

    /**
     * Each state's transitions out, by name.
     *
     * @return the transitions, by state
     */
    public Map<UUID, List<TransitionRecord>> getTransitionsByFromState() {
        return jdbcClient.sql("SELECT * FROM schema_state_transition WHERE removal_id IS NULL ORDER BY from_state_id, name")
                .query((rs, _) -> Map.entry(rs.getObject("from_state_id", UUID.class), mapTransition(rs)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    // --- Removal marks: nothing here is deleted ---

    /** table is one of this class's own table names, never caller-supplied. */
    private void mark(String table, UUID id, UUID removal) {
        jdbcClient.sql("UPDATE " + table + " SET removal_id = :removal WHERE id = :id AND removal_id IS NULL")
                .param("id", id).param(PARAM_REMOVAL, removal).update();
    }

    /** Every property and group under the owner, at any depth. column is one of this class's COL_PARENT_* constants. */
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

    /** The machines {@code which} selects, with their states and transitions. which is one of this class's own conditions. */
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

    /**
     * A stored guard condition, as JSON.
     *
     * @param json the stored JSON; may be null
     * @return the guard, or null
     */
    public JsonNode parseGuardCondition(String json) {
        if (json == null) return null;
        try {
            return MAPPER.readTree(json);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to parse guard condition JSON: " + json, e);
        }
    }

    /**
     * A stored diagram layout, as JSON.
     *
     * @param json the stored JSON; may be null
     * @return the layout, or null
     */
    public JsonNode parseLayout(String json) {
        if (json == null) return null;
        try {
            return MAPPER.readTree(json);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to parse layout JSON: " + json, e);
        }
    }

    /**
     * A guard condition as stored: null for no guard, a JSON null included.
     *
     * @param node the JSON; may be null
     * @return the JSON text, or null
     */
    public String serializeGuardCondition(JsonNode node) {
        // A JSON null (NullNode, e.g. from a REST payload's "guardCondition": null) is "no guard",
        // same as a Java null -- store real SQL NULL, not the string "null".
        if (node == null || node.isNull()) return null;
        return node.toString();
    }
}
