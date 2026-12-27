/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Category decision pipelines, one per item type (a unique index), identified by their type. Stored as JSON with their
 * diagram layout, which evaluation never reads. Writing a pipeline always rewrites its watches too, so they can't get
 * out of step. The PipelineSource that preparing a write reads through.
 */
@Component
public class CategoryDecisionPipelineStore implements PipelineSource, CategoryDecisionPipelineStoreWriter {

    private static final String PARAM_ITEM_TYPE_ID = "itemTypeId";
    private static final String COL_ITEM_TYPE_ID = "item_type_id";
    private static final String COL_PIPELINE = "pipeline";
    private static final String COL_LAYOUT = "layout";
    private static final String SELECT_ROW = """
            SELECT id, item_type_id, pipeline::text AS pipeline, layout::text AS layout
            FROM category_decision_pipeline
            """;

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     * @param objectMapper writes and reads the pipelines as JSON
     */
    public CategoryDecisionPipelineStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    // Empty changedFactIds short-circuits before touching the database -- an entry with nothing
    // watchable in it (no property/state change at all) can never match any pipeline's watch row,
    // and an empty SQL IN-list is invalid syntax anyway.
    @Override
    public Optional<Pipeline> pipelineWatching(UUID itemTypeId, Set<UUID> changedFactIds) {
        if (changedFactIds.isEmpty()) return Optional.empty();
        return jdbcClient.sql("""
                SELECT p.pipeline::text AS pipeline
                FROM category_decision_pipeline p
                WHERE p.item_type_id = :itemTypeId
                  AND EXISTS (
                      SELECT 1 FROM category_decision_pipeline_watch w
                      WHERE w.pipeline_id = p.id AND w.fact_id IN (:factIds)
                  )
                """)
                .param(PARAM_ITEM_TYPE_ID, itemTypeId)
                .param("factIds", changedFactIds)
                .query((rs, _) -> readPipeline(rs.getString(COL_PIPELINE)))
                .optional();
    }

    @Override
    public List<Pipeline> pipelinesWatchingAny(Set<UUID> factIds) {
        if (factIds.isEmpty()) return List.of();
        return jdbcClient.sql("""
                SELECT p.pipeline::text AS pipeline FROM category_decision_pipeline p
                WHERE EXISTS (SELECT 1 FROM category_decision_pipeline_watch w WHERE w.pipeline_id = p.id AND w.fact_id IN (:factIds))
                """)
                .param("factIds", factIds)
                .query((rs, _) -> readPipeline(rs.getString(COL_PIPELINE)))
                .list();
    }

    @Override
    public Optional<Pipeline> pipelineFor(UUID itemTypeId) {
        return jdbcClient.sql("SELECT pipeline::text AS pipeline FROM category_decision_pipeline WHERE item_type_id = :itemTypeId")
                .param(PARAM_ITEM_TYPE_ID, itemTypeId)
                .query((rs, _) -> readPipeline(rs.getString(COL_PIPELINE)))
                .optional();
    }

    @Override
    public PipelineRecord createPipeline(UUID itemTypeId, Pipeline pipeline, PipelineLayout layout) {
        UUID id = jdbcClient.sql("""
                INSERT INTO category_decision_pipeline (item_type_id, pipeline, layout)
                VALUES (:itemTypeId, :pipeline::jsonb, :layout::jsonb) RETURNING id
                """)
                .param(PARAM_ITEM_TYPE_ID, itemTypeId)
                .param(COL_PIPELINE, writePipeline(pipeline))
                .param(COL_LAYOUT, writeLayout(layout))
                .query(UUID.class).single();
        writeWatches(id, pipeline);
        return new PipelineRecord(id, itemTypeId, pipeline, layout);
    }

    // Empty when there's no such pipeline -- e.g. someone else deleted it meanwhile.
    @Override
    public Optional<PipelineRecord> updatePipeline(UUID id, Pipeline pipeline, PipelineLayout layout) {
        Optional<UUID> itemTypeId = jdbcClient.sql("""
                UPDATE category_decision_pipeline SET pipeline = :pipeline::jsonb, layout = :layout::jsonb
                WHERE id = :id
                RETURNING item_type_id
                """)
                .param(COL_PIPELINE, writePipeline(pipeline))
                .param(COL_LAYOUT, writeLayout(layout))
                .param("id", id)
                .query(UUID.class)
                .optional();
        itemTypeId.ifPresent(_ -> writeWatches(id, pipeline));
        return itemTypeId.map(itemType -> new PipelineRecord(id, itemType, pipeline, layout));
    }

    // Re-derived wholesale from the pipeline's own graph, not diffed against what's already stored
    // -- a pipeline's watch set is small and this never runs on a mutation's own critical path (only
    // on pipeline create/update, by an admin), so there's no cost worth optimizing away here.
    private void writeWatches(UUID pipelineId, Pipeline pipeline) {
        jdbcClient.sql("DELETE FROM category_decision_pipeline_watch WHERE pipeline_id = :pipelineId")
                .param("pipelineId", pipelineId)
                .update();
        for (UUID factId : WatchDerivation.derive(pipeline)) {
            jdbcClient.sql("INSERT INTO category_decision_pipeline_watch (pipeline_id, fact_id) VALUES (:pipelineId, :factId)")
                    .param("pipelineId", pipelineId)
                    .param("factId", factId)
                    .update();
        }
    }

    @Override
    public void deletePipeline(UUID id) {
        jdbcClient.sql("DELETE FROM category_decision_pipeline WHERE id = :id").param("id", id).update();
    }

    @Override
    public List<PipelineRecord> getAllPipelines() {
        // A removed item type's pipeline is dormant with it.
        return jdbcClient.sql(SELECT_ROW + " WHERE item_type_id IN (SELECT id FROM schema_item WHERE removal_id IS NULL) ORDER BY item_type_id")
                .query((rs, _) -> new PipelineRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject(COL_ITEM_TYPE_ID, UUID.class),
                        readPipeline(rs.getString(COL_PIPELINE)),
                        readLayout(rs.getString(COL_LAYOUT))))
                .list();
    }

    @Override
    public Optional<PipelineRecord> findById(UUID id) {
        return jdbcClient.sql(SELECT_ROW + " WHERE id = :id")
                .param("id", id)
                .query((rs, _) -> new PipelineRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject(COL_ITEM_TYPE_ID, UUID.class),
                        readPipeline(rs.getString(COL_PIPELINE)),
                        readLayout(rs.getString(COL_LAYOUT))))
                .optional();
    }

    // The admin surface's primary lookup -- one item type has at most one pipeline (see this class's
    // own comment), so "the pipeline for this item type" is a direct lookup, not a filtered list.
    @Override
    public Optional<PipelineRecord> findByItemTypeId(UUID itemTypeId) {
        return jdbcClient.sql(SELECT_ROW + " WHERE item_type_id = :itemTypeId AND item_type_id IN (SELECT id FROM schema_item WHERE removal_id IS NULL)")
                .param(PARAM_ITEM_TYPE_ID, itemTypeId)
                .query((rs, _) -> new PipelineRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject(COL_ITEM_TYPE_ID, UUID.class),
                        readPipeline(rs.getString(COL_PIPELINE)),
                        readLayout(rs.getString(COL_LAYOUT))))
                .optional();
    }

    private String writePipeline(Pipeline pipeline) {
        try {
            return objectMapper.writeValueAsString(pipeline);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to serialize a pipeline", e);
        }
    }

    private Pipeline readPipeline(String json) {
        try {
            return objectMapper.readValue(json, Pipeline.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize stored pipeline", e);
        }
    }

    private String writeLayout(PipelineLayout layout) {
        try {
            return objectMapper.writeValueAsString(layout);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to serialize pipeline layout", e);
        }
    }

    private PipelineLayout readLayout(String json) {
        try {
            return objectMapper.readValue(json, PipelineLayout.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize stored pipeline layout", e);
        }
    }
}
