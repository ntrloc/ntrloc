package org.ntrloc.graph.changeset;

import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

// A changeset's pipeline overrides (table changeset_pipeline): each pipeline whole, its graph and layout as JSON, as
// CategoryDecisionPipelineStore holds them. Written only by ChangesetPipelineService.
@Component
public class ChangesetPipelineStore implements ChangesetPipelineStoreWriter {

    private static final String PARAM_CHANGESET_ID = "changesetId";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public ChangesetPipelineStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<PipelineOverride> pipelineOverrides(UUID changesetId) {
        return jdbcClient.sql("""
                SELECT item_type_id, enabled, pipeline::text AS pipeline, layout::text AS layout, base_position
                FROM changeset_pipeline WHERE changeset_id = :changesetId ORDER BY item_type_id
                """)
                .param(PARAM_CHANGESET_ID, changesetId)
                .query((rs, _) -> new PipelineOverride(rs.getObject("item_type_id", UUID.class), rs.getBoolean("enabled"),
                        objectMapper.readValue(rs.getString("pipeline"), Pipeline.class),
                        objectMapper.readValue(rs.getString("layout"), PipelineLayout.class), rs.getLong("base_position")))
                .list();
    }

    @Override
    public void putPipeline(UUID changesetId, PipelineOverride o) {
        jdbcClient.sql("""
                INSERT INTO changeset_pipeline (changeset_id, item_type_id, enabled, pipeline, layout, base_position)
                VALUES (:changesetId, :itemTypeId, :enabled, CAST(:pipeline AS jsonb), CAST(:layout AS jsonb), :base)
                ON CONFLICT (changeset_id, item_type_id) DO UPDATE SET enabled = EXCLUDED.enabled, pipeline = EXCLUDED.pipeline,
                    layout = EXCLUDED.layout, base_position = EXCLUDED.base_position
                """)
                .param(PARAM_CHANGESET_ID, changesetId).param("itemTypeId", o.itemTypeId()).param("enabled", o.enabled())
                .param("pipeline", objectMapper.writeValueAsString(o.pipeline())).param("layout", objectMapper.writeValueAsString(o.layout()))
                .param("base", o.basePosition())
                .update();
    }

    @Override
    public void removePipeline(UUID changesetId, UUID itemTypeId) {
        jdbcClient.sql("DELETE FROM changeset_pipeline WHERE changeset_id = :changesetId AND item_type_id = :itemTypeId")
                .param(PARAM_CHANGESET_ID, changesetId).param("itemTypeId", itemTypeId).update();
    }
}
