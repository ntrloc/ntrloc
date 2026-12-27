/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.engine.impl.persistence.entity.ResourceEntity;
import org.flowable.engine.impl.persistence.entity.ResourceEntityImpl;
import org.flowable.engine.impl.persistence.entity.data.ResourceDataManager;

import java.util.List;

/**
 * Backs the raw BPMN/DMN/CMMN XML bytes with our own process_resource table, so how diagrams are stored is this app's
 * to decide.
 */
public class ResourceDataManagerImpl extends AbstractProcessDataManager implements ResourceDataManager {

    private static final String PARAM_DEPLOYMENT_ID = "deploymentId";
    private static final String PARAM_BYTES = "bytes";

    /** Creates the data manager. */
    public ResourceDataManagerImpl() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public ResourceEntity create() {
        return new ResourceEntityImpl();
    }

    @Override
    public ResourceEntity findById(String id) {
        return jdbcClient().sql("SELECT id, deployment_id, name, bytes FROM process_resource WHERE id = :id")
                .param("id", id)
                .query(this::cacheOrMap)
                .optional()
                .orElse(null);
    }

    @Override
    public void insert(ResourceEntity entity) {
        assignIdIfMissing(entity);
        jdbcClient().sql("INSERT INTO process_resource (id, deployment_id, name, bytes) VALUES (:id, :deploymentId, :name, :bytes)")
                .param("id", entity.getId())
                .param(PARAM_DEPLOYMENT_ID, entity.getDeploymentId())
                .param("name", entity.getName())
                .param(PARAM_BYTES, entity.getBytes())
                .update();
        session().cache(ResourceEntity.class, entity.getId(), entity);
    }

    @Override
    public ResourceEntity update(ResourceEntity entity) {
        jdbcClient().sql("UPDATE process_resource SET deployment_id = :deploymentId, name = :name, bytes = :bytes WHERE id = :id")
                .param("id", entity.getId())
                .param(PARAM_DEPLOYMENT_ID, entity.getDeploymentId())
                .param("name", entity.getName())
                .param(PARAM_BYTES, entity.getBytes())
                .update();
        session().cache(ResourceEntity.class, entity.getId(), entity);
        return entity;
    }

    @Override
    public void delete(String id) {
        jdbcClient().sql("DELETE FROM process_resource WHERE id = :id").param("id", id).update();
        session().evict(ResourceEntity.class, id);
    }

    @Override
    public void delete(ResourceEntity entity) {
        delete(entity.getId());
    }

    @Override
    public void deleteResourcesByDeploymentId(String deploymentId) {
        jdbcClient().sql("DELETE FROM process_resource WHERE deployment_id = :deploymentId")
                .param(PARAM_DEPLOYMENT_ID, deploymentId)
                .update();
    }

    @Override
    public ResourceEntity findResourceByDeploymentIdAndResourceName(String deploymentId, String resourceName) {
        return jdbcClient().sql("SELECT id, deployment_id, name, bytes FROM process_resource WHERE deployment_id = :deploymentId AND name = :name")
                .param(PARAM_DEPLOYMENT_ID, deploymentId)
                .param("name", resourceName)
                .query(this::cacheOrMap)
                .optional()
                .orElse(null);
    }

    @Override
    public List<ResourceEntity> findResourcesByDeploymentId(String deploymentId) {
        return jdbcClient().sql("SELECT id, deployment_id, name, bytes FROM process_resource WHERE deployment_id = :deploymentId")
                .param(PARAM_DEPLOYMENT_ID, deploymentId)
                .query(this::cacheOrMap)
                .list();
    }

    private ResourceEntity cacheOrMap(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        String id = rs.getString("id");
        ResourceEntity cached = session().getCached(ResourceEntity.class, id);
        if (cached != null) {
            return cached;
        }
        ResourceEntity mapped = mapRow(rs);
        session().cache(ResourceEntity.class, id, mapped);
        return mapped;
    }

    private ResourceEntity mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        ResourceEntityImpl entity = new ResourceEntityImpl();
        entity.setId(rs.getString("id"));
        entity.setDeploymentId(rs.getString("deployment_id"));
        entity.setName(rs.getString("name"));
        entity.setBytes(rs.getBytes(PARAM_BYTES));
        return entity;
    }
}
