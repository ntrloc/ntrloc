/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.engine.impl.ExecutionQueryImpl;
import org.flowable.engine.impl.ProcessInstanceQueryImpl;
import org.flowable.engine.impl.persistence.entity.ExecutionEntity;
import org.flowable.engine.impl.persistence.entity.ExecutionEntityImpl;
import org.flowable.engine.impl.persistence.entity.data.ExecutionDataManager;
import org.flowable.engine.runtime.Execution;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.variable.service.impl.persistence.entity.VariableInstanceEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Executions and process instances, in process_execution. Finders return the session's cached object when there is one:
 * the engine mutates an execution in place across lookups and expects the same object each time.
 */
public class ExecutionDataManagerImpl extends AbstractProcessDataManager implements ExecutionDataManager {

    private static final String COL_REVISION = "revision";
    private static final String PARAM_PARENT_ID = "parentId";

    /** Creates the data manager. */
    public ExecutionDataManagerImpl() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public ExecutionEntity create() {
        return new ExecutionEntityImpl();
    }

    @Override
    public ExecutionEntity findById(String id) {
        return jdbcClient().sql(SELECT + " WHERE id = :id")
                .param("id", id)
                .query(this::cacheOrMap)
                .optional()
                .orElse(null);
    }

    @Override
    public void insert(ExecutionEntity entity) {
        assignIdIfMissing(entity);
        // Flowable can insert the same execution twice in one command (a fork does); the second time is a no-op, as it
        // is in MyBatis.
        if (session().getCached(ExecutionEntity.class, entity.getId()) == entity) {
            return;
        }
        jdbcClient().sql("""
                INSERT INTO process_execution
                    (id, revision, process_instance_id, parent_id, root_process_instance_id, super_execution_id,
                     process_definition_id, business_key, activity_id, is_active, is_scope, is_concurrent, is_ended)
                VALUES
                    (:id, :revision, :processInstanceId, :parentId, :rootProcessInstanceId, :superExecutionId,
                     :processDefinitionId, :businessKey, :activityId, :isActive, :isScope, :isConcurrent, :isEnded)
                """)
                .param("id", entity.getId())
                .param(COL_REVISION, Math.max(entity.getRevision(), 1))
                .param("processInstanceId", entity.getProcessInstanceId())
                .param(PARAM_PARENT_ID, entity.getParentId())
                .param("rootProcessInstanceId", entity.getRootProcessInstanceId())
                .param("superExecutionId", entity.getSuperExecutionId())
                .param("processDefinitionId", entity.getProcessDefinitionId())
                .param("businessKey", entity.getBusinessKey())
                .param("activityId", entity.getActivityId())
                .param("isActive", entity.isActive())
                .param("isScope", entity.isScope())
                .param("isConcurrent", entity.isConcurrent())
                .param("isEnded", entity.isEnded())
                .update();
        session().cache(ExecutionEntity.class, entity.getId(), entity);
        // See ProcessSession's class comment: the engine frequently mutates this exact object's
        // fields (activityId/currentFlowElement as the token moves, isActive/isEnded, ...) without
        // calling update() again itself -- this ensures whatever the fields are by the end of the
        // command still gets persisted.
        session().registerFlush(ExecutionEntity.class, entity.getId(), entity, () -> update(entity));
    }

    /** Revision-checked: parallel joins and job claims rely on a concurrent update losing. */
    @Override
    public ExecutionEntity update(ExecutionEntity entity) {
        int rowsAffected = jdbcClient().sql("""
                UPDATE process_execution SET
                    process_instance_id = :processInstanceId, parent_id = :parentId,
                    root_process_instance_id = :rootProcessInstanceId, super_execution_id = :superExecutionId,
                    process_definition_id = :processDefinitionId, business_key = :businessKey,
                    activity_id = :activityId, is_active = :isActive, is_scope = :isScope,
                    is_concurrent = :isConcurrent, is_ended = :isEnded, revision = revision + 1
                WHERE id = :id AND revision = :revision
                """)
                .param("id", entity.getId())
                .param(COL_REVISION, entity.getRevision())
                .param("processInstanceId", entity.getProcessInstanceId())
                .param(PARAM_PARENT_ID, entity.getParentId())
                .param("rootProcessInstanceId", entity.getRootProcessInstanceId())
                .param("superExecutionId", entity.getSuperExecutionId())
                .param("processDefinitionId", entity.getProcessDefinitionId())
                .param("businessKey", entity.getBusinessKey())
                .param("activityId", entity.getActivityId())
                .param("isActive", entity.isActive())
                .param("isScope", entity.isScope())
                .param("isConcurrent", entity.isConcurrent())
                .param("isEnded", entity.isEnded())
                .update();
        if (rowsAffected == 0) {
            throw new org.flowable.common.engine.api.FlowableOptimisticLockingException(
                    "Execution " + entity.getId() + " was updated by another transaction concurrently");
        }
        entity.setRevision(entity.getRevisionNext());
        session().cache(ExecutionEntity.class, entity.getId(), entity);
        return entity;
    }

    /**
     * Deletes the process's variables when it ends: Flowable relies on a foreign key for that, and these tables have
     * none.
     */
    @Override
    public void delete(String id) {
        List<String> variableIds = jdbcClient().sql("SELECT id FROM process_variable WHERE execution_id = :id")
                .param("id", id)
                .query(String.class)
                .list();
        session().evictAll(VariableInstanceEntity.class, variableIds);
        jdbcClient().sql("DELETE FROM process_variable WHERE execution_id = :id").param("id", id).update();
        jdbcClient().sql("DELETE FROM process_execution WHERE id = :id").param("id", id).update();
        session().evict(ExecutionEntity.class, id);
    }

    @Override
    public void delete(ExecutionEntity entity) {
        // Flowable leaves a process's participant links behind when it ends normally; they go here.
        if (entity.getId().equals(entity.getProcessInstanceId())) {
            jdbcClient().sql("DELETE FROM process_task_identitylink WHERE process_instance_id = :id")
                    .param("id", entity.getProcessInstanceId())
                    .update();
        }
        delete(entity.getId());
    }

    @Override
    public ExecutionEntity findSubProcessInstanceBySuperExecutionId(String superExecutionId) {
        return jdbcClient().sql(SELECT + " WHERE super_execution_id = :id")
                .param("id", superExecutionId)
                .query(this::cacheOrMap)
                .optional()
                .orElse(null);
    }

    @Override
    public List<ExecutionEntity> findChildExecutionsByParentExecutionId(String parentExecutionId) {
        return jdbcClient().sql(SELECT + " WHERE parent_id = :id")
                .param("id", parentExecutionId)
                .query(this::cacheOrMap)
                .list();
    }

    @Override
    public List<ExecutionEntity> findChildExecutionsByProcessInstanceId(String processInstanceId) {
        return jdbcClient().sql(SELECT + " WHERE process_instance_id = :id AND id <> :id")
                .param("id", processInstanceId)
                .query(this::cacheOrMap)
                .list();
    }

    @Override
    public List<ExecutionEntity> findExecutionsByParentExecutionAndActivityIds(String parentExecutionId, Collection<String> activityIds) {
        return jdbcClient().sql(SELECT + " WHERE parent_id = :parentId AND activity_id IN (:activityIds)")
                .param(PARAM_PARENT_ID, parentExecutionId)
                .param("activityIds", activityIds)
                .query(this::cacheOrMap)
                .list();
    }

    @Override
    public long findExecutionCountByQueryCriteria(ExecutionQueryImpl executionQuery) {
        return 0;
    }

    @Override
    public List<ExecutionEntity> findExecutionsByQueryCriteria(ExecutionQueryImpl executionQuery) {
        return new ArrayList<>();
    }

    @Override
    public long findProcessInstanceCountByQueryCriteria(ProcessInstanceQueryImpl processInstanceQuery) {
        return 0;
    }

    @Override
    public List<ProcessInstance> findProcessInstanceByQueryCriteria(ProcessInstanceQueryImpl processInstanceQuery) {
        return new ArrayList<>();
    }

    @Override
    public List<ExecutionEntity> findExecutionsByRootProcessInstanceId(String rootProcessInstanceId) {
        return jdbcClient().sql(SELECT + " WHERE root_process_instance_id = :id")
                .param("id", rootProcessInstanceId)
                .query(this::cacheOrMap)
                .list();
    }

    @Override
    public List<ExecutionEntity> findExecutionsByProcessInstanceId(String processInstanceId) {
        return jdbcClient().sql(SELECT + " WHERE process_instance_id = :id")
                .param("id", processInstanceId)
                .query(this::cacheOrMap)
                .list();
    }

    @Override
    public List<ProcessInstance> findProcessInstanceAndVariablesByQueryCriteria(ProcessInstanceQueryImpl processInstanceQuery) {
        return new ArrayList<>();
    }

    /**
     * Flushes first: a parallel join counts inactive executions right after marking one inactive in memory, and must
     * see it.
     */
    @Override
    public Collection<ExecutionEntity> findInactiveExecutionsByProcessInstanceId(String processInstanceId) {
        session().flush();
        return jdbcClient().sql(SELECT + " WHERE process_instance_id = :id AND is_active = FALSE")
                .param("id", processInstanceId)
                .query(this::cacheOrMap)
                .list();
    }

    @Override
    public Collection<ExecutionEntity> findInactiveExecutionsByActivityIdAndProcessInstanceId(String activityId, String processInstanceId) {
        session().flush();
        return jdbcClient().sql(SELECT + " WHERE process_instance_id = :pid AND activity_id = :aid AND is_active = FALSE")
                .param("pid", processInstanceId)
                .param("aid", activityId)
                .query(this::cacheOrMap)
                .list();
    }

    @Override
    public List<String> findProcessInstanceIdsByProcessDefinitionId(String processDefinitionId) {
        return jdbcClient().sql("SELECT id FROM process_execution WHERE process_definition_id = :id AND id = process_instance_id")
                .param("id", processDefinitionId)
                .query(String.class)
                .list();
    }

    @Override
    public List<Execution> findExecutionsByNativeQuery(Map<String, Object> parameterMap) {
        return new ArrayList<>();
    }

    @Override
    public List<ProcessInstance> findProcessInstanceByNativeQuery(Map<String, Object> parameterMap) {
        return new ArrayList<>();
    }

    @Override
    public long findExecutionCountByNativeQuery(Map<String, Object> parameterMap) {
        return 0;
    }

    @Override
    public long countActiveExecutionsByParentId(String parentId) {
        return jdbcClient().sql("SELECT COUNT(*) FROM process_execution WHERE parent_id = :id AND is_active = TRUE")
                .param("id", parentId)
                .query(Long.class)
                .single();
    }

    @Override
    public void updateExecutionTenantIdForDeployment(String deploymentId, String newTenantId) {
        // no-op: tenants aren't modeled in this proof.
    }

    @Override
    public void updateAllExecutionRelatedEntityCountFlags(boolean newValue) {
        // no-op: the "entity count" optimization isn't relevant to this custom persistence.
    }

    @Override
    public void updateProcessInstanceLockTime(String processInstanceId, java.util.Date lockDate, String lockOwner, java.util.Date expirationTime) {
        // no-op: process-instance locking isn't modeled in this proof -- fine for a single
        // synchronous, single-threaded process, would need real support before concurrent access.
    }

    @Override
    public void clearProcessInstanceLockTime(String processInstanceId) {
        // no-op, see updateProcessInstanceLockTime.
    }

    @Override
    public void clearAllProcessInstanceLockTimes(String lockOwner) {
        // no-op, see updateProcessInstanceLockTime.
    }

    private static final String SELECT = """
            SELECT id, revision, process_instance_id, parent_id, root_process_instance_id, super_execution_id,
                   process_definition_id, business_key, activity_id, is_active, is_scope, is_concurrent, is_ended
            FROM process_execution
            """;

    private ExecutionEntity cacheOrMap(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        String id = rs.getString("id");
        ExecutionEntity cached = session().getCached(ExecutionEntity.class, id);
        if (cached != null) {
            return cached;
        }
        ExecutionEntity mapped = mapRow(rs);
        session().cache(ExecutionEntity.class, id, mapped);
        // Same reasoning as insert()'s registerFlush call -- a freshly-loaded execution can be
        // mutated in place just as easily as one this command itself created.
        session().registerFlush(ExecutionEntity.class, id, mapped, () -> update(mapped));
        return mapped;
    }

    private ExecutionEntity mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        ExecutionEntityImpl entity = new ExecutionEntityImpl();
        entity.setId(rs.getString("id"));
        entity.setRevision(rs.getInt(COL_REVISION));
        entity.setProcessInstanceId(rs.getString("process_instance_id"));
        entity.setParentId(rs.getString("parent_id"));
        entity.setRootProcessInstanceId(rs.getString("root_process_instance_id"));
        entity.setSuperExecutionId(rs.getString("super_execution_id"));
        entity.setProcessDefinitionId(rs.getString("process_definition_id"));
        entity.setBusinessKey(rs.getString("business_key"));
        entity.setActivityId(rs.getString("activity_id"));
        entity.setActive(rs.getBoolean("is_active"));
        entity.setScope(rs.getBoolean("is_scope"));
        entity.setConcurrent(rs.getBoolean("is_concurrent"));
        entity.setEnded(rs.getBoolean("is_ended"));
        return entity;
    }
}
