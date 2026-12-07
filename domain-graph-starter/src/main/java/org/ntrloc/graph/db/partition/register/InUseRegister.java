package org.ntrloc.graph.db.partition.register;

import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What's in use across the inventory, per item type or link type (table register_in_use; docs/ntrloc-schema-evolution-plan.md
 * step 5.3), and the reads it's worked out from. Written only by InUse.
 */
@Component
public class InUseRegister {

    /** revisions: ascending. cardinalities: each property's, by its id. */
    public record InUse(List<Integer> revisions, Map<UUID, Set<PropertyCardinality>> cardinalities, Set<UUID> deprecatedHeld) {}

    private static final TypeReference<Map<UUID, Set<PropertyCardinality>>> CARDINALITIES = new TypeReference<>() {};
    private static final String OWNER = "owner";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public InUseRegister(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    public Optional<InUse> get(UUID ownerId) {
        return jdbcClient.sql("SELECT revisions, cardinalities::text AS cardinalities, deprecated_held FROM register_in_use WHERE owner_id = :owner")
                .param(OWNER, ownerId).query(this::inUse).optional();
    }

    /** The properties some item type or link type has as a list or set in a revision in use. */
    public Set<UUID> heldAsList() {
        return Set.copyOf(jdbcClient.sql("""
                SELECT DISTINCT c.key FROM register_in_use, jsonb_each(cardinalities) c
                WHERE c.value @> '["LIST"]' OR c.value @> '["SET"]'
                """).query((rs, _) -> UUID.fromString(rs.getString(1))).list());
    }

    /** Every owner's row, by owner id. */
    public Map<UUID, InUse> all() {
        Map<UUID, InUse> all = new java.util.HashMap<>();
        jdbcClient.sql("SELECT owner_id, revisions, cardinalities::text AS cardinalities, deprecated_held FROM register_in_use")
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> all.put(rs.getObject("owner_id", UUID.class), inUse(rs, 0)));
        return all;
    }

    /** Writes the owner's row; true when it changed. */
    public boolean put(UUID ownerId, InUse inUse) {
        return jdbcClient.sql("""
                INSERT INTO register_in_use (owner_id, revisions, cardinalities, deprecated_held)
                VALUES (:owner, :revisions, CAST(:cardinalities AS jsonb), :held)
                ON CONFLICT (owner_id) DO UPDATE SET revisions = EXCLUDED.revisions, cardinalities = EXCLUDED.cardinalities,
                    deprecated_held = EXCLUDED.deprecated_held
                WHERE (register_in_use.revisions, register_in_use.cardinalities, register_in_use.deprecated_held)
                    IS DISTINCT FROM (EXCLUDED.revisions, EXCLUDED.cardinalities, EXCLUDED.deprecated_held)
                """)
                .param(OWNER, ownerId).param("revisions", inUse.revisions().toArray(Integer[]::new))
                .param("cardinalities", objectMapper.writeValueAsString(inUse.cardinalities()))
                .param("held", inUse.deprecatedHeld().stream().sorted().toArray(UUID[]::new))
                .update() > 0;
    }

    /** Serializes work on one owner's row until the transaction ends. */
    public void lock(UUID ownerId) {
        jdbcClient.sql("SELECT pg_advisory_xact_lock(hashtextextended(CAST(:owner AS text), 5003))").param(OWNER, ownerId)
                .query((rs, _) -> 1).single();
    }

    /** The structural revisions items of this type are at, ascending; a skip over the conformance index. */
    public List<Integer> itemRevisions(UUID itemTypeId) {
        return distinct("register_item_conformance", "item_type_id", "structural_revision", itemTypeId);
    }

    /** The revisions links of this type are at, ascending. */
    public List<Integer> linkRevisions(UUID linkTypeId) {
        return distinct("register_link_conformance", "link_type_id", "revision", linkTypeId);
    }

    // table and columns are this class's own.
    private List<Integer> distinct(String table, String ownerColumn, String revisionColumn, UUID ownerId) {
        return jdbcClient.sql("""
                WITH RECURSIVE r(revision) AS (
                    SELECT min(%3$s) FROM %1$s WHERE %2$s = :owner
                    UNION ALL
                    SELECT (SELECT min(%3$s) FROM %1$s WHERE %2$s = :owner AND %3$s > r.revision) FROM r WHERE r.revision IS NOT NULL
                ) SELECT revision FROM r WHERE revision IS NOT NULL
                """.formatted(table, ownerColumn, revisionColumn)).param(OWNER, ownerId).query(Integer.class).list();
    }

    /** Whether any committed item of this type holds a value for the property. */
    public boolean anyItemHolding(UUID itemTypeId, UUID propertyId, boolean binary) {
        String sql = binary ? """
                SELECT EXISTS (SELECT 1 FROM register_binary_property rbp JOIN register_item ri ON ri.id = rbp.register_item_id
                    WHERE ri.item_type_id = :owner AND ri.state = 'COMMITTED' AND rbp.property_id = :property)
                """ : """
                SELECT EXISTS (SELECT 1 FROM register_item ri JOIN %s rt ON rt.register_item_id = ri.id
                    WHERE ri.item_type_id = :owner AND ri.state = 'COMMITTED' AND jsonb_exists(rt.properties, CAST(:property AS text)))
                """.formatted(RegisterStore.tableNameFor(itemTypeId));
        return Boolean.TRUE.equals(jdbcClient.sql(sql).param(OWNER, itemTypeId).param("property", binary ? propertyId : propertyId.toString())
                .query(Boolean.class).single());
    }

    /** Whether any committed link of this type holds a value for the property. */
    public boolean anyLinkHolding(UUID linkTypeId, UUID propertyId) {
        return Boolean.TRUE.equals(jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM register_link rl JOIN %s rt ON rt.register_link_id = rl.id
                    WHERE rl.state = 'COMMITTED' AND jsonb_exists(rt.properties, CAST(:property AS text)))
                """.formatted(RegisterStore.linkTableNameFor(linkTypeId))).param("property", propertyId.toString()).query(Boolean.class).single());
    }

    private InUse inUse(ResultSet rs, int row) throws SQLException {
        return new InUse(Arrays.asList((Integer[]) array(rs.getArray("revisions"))),
                objectMapper.readValue(rs.getString("cardinalities"), CARDINALITIES),
                Set.of((UUID[]) array(rs.getArray("deprecated_held"))));
    }

    private static Object array(Array array) throws SQLException {
        return array.getArray();
    }
}
