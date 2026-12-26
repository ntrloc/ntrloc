/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.common.engine.api.FlowableOptimisticLockingException;
import org.flowable.common.engine.impl.context.Context;
import org.flowable.common.engine.impl.persistence.entity.ByteArrayRef;
import org.flowable.job.service.impl.persistence.entity.AbstractRuntimeJobEntity;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Date;
import java.util.List;

/**
 * The five runtime job kinds, all in process_job, told apart by job_kind. Suspended and dead-letter jobs are never
 * locked, so their lock fields are no-ops.
 */
// java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.
@SuppressWarnings("java:S2143")
abstract class AbstractJobDataManager<T extends AbstractRuntimeJobEntity> extends AbstractProcessDataManager {

    private static final String COL_REVISION = "revision";
    private static final String COL_CATEGORY = "category";
    private static final String PARAM_EXECUTION_ID = "executionId";
    private static final String PARAM_PROCESS_INSTANCE_ID = "processInstanceId";
    private static final String PARAM_CORRELATION_ID = "correlationId";
    private static final String COL_RETRIES = "retries";

    /** Every job query's columns, shared with the subclasses' own finders so the list can't drift. */
    protected static final String SELECT_COLUMNS = """
            SELECT id, revision, category, job_type, job_handler_type, job_handler_configuration,
                   lock_owner, lock_expiration_time, is_exclusive, execution_id, process_instance_id,
                   process_definition_id, element_id, element_name, scope_id, sub_scope_id, scope_type,
                   scope_definition_id, correlation_id, retries, exception_message, exception_stack_id,
                   custom_values_id, due_date, repeat_cycle, end_date, max_iterations, create_time
            FROM process_job
            """;

    private static final String SELECT = SELECT_COLUMNS + " WHERE job_kind = :kind";

    /**
     * This manager's job kind, as stored in job_kind.
     *
     * @return the kind
     */
    protected abstract String jobKind();

    /**
     * A new, empty entity of this manager's kind.
     *
     * @return the entity
     */
    protected abstract T newEntity();

    /**
     * The entity type this manager's rows map to.
     *
     * @return the type
     */
    protected abstract Class<T> entityType();

    /**
     * The entity's lock owner: none here, for the kinds that are never locked; the kinds that are override it.
     *
     * @param entity the job
     * @return its lock owner, or null
     */
    @SuppressWarnings("java:S1172")
    protected String lockOwner(T entity) {
        return null;
    }

    /**
     * Sets the entity's lock owner: a no-op here, for the kinds that are never locked.
     *
     * @param entity the job
     * @param lockOwner the lock owner
     */
    protected void setLockOwner(T entity, String lockOwner) {
        // no-op: not modeled on this job kind's entity interface.
    }

    /**
     * The entity's lock expiration: none here, for the kinds that are never locked.
     *
     * @param entity the job
     * @return its lock expiration, or null
     */
    @SuppressWarnings("java:S1172")
    protected Date lockExpirationTime(T entity) {
        return null;
    }

    /**
     * Sets the entity's lock expiration: a no-op here, for the kinds that are never locked.
     *
     * @param entity the job
     * @param time the lock expiration
     */
    protected void setLockExpirationTime(T entity, Date time) {
        // no-op: not modeled on this job kind's entity interface.
    }

    /**
     * A new job of this kind, not yet stored.
     *
     * @return the job
     */
    public T create() {
        return newEntity();
    }

    /**
     * The job of this kind with this id.
     *
     * @param id the job's id
     * @return the job, or null
     */
    public T findById(String id) {
        return jdbcClient().sql(SELECT + " AND id = :id")
                .param("kind", jobKind())
                .param("id", id)
                .query(this::cacheOrMap)
                .optional()
                .orElse(null);
    }

    /**
     * An upsert: Flowable moves a job between kinds by inserting the new kind with the same id, then deleting the old
     * one. With one row per job, that insert updates the row's kind, and delete() only removes rows of this manager's
     * kind.
     *
     * @param entity the job to store
     */
    public void insert(T entity) {
        assignIdIfMissing(entity);
        jdbcClient().sql("""
                INSERT INTO process_job
                    (id, revision, job_kind, category, job_type, job_handler_type, job_handler_configuration,
                     lock_owner, lock_expiration_time, is_exclusive, execution_id, process_instance_id,
                     process_definition_id, element_id, element_name, scope_id, sub_scope_id, scope_type,
                     scope_definition_id, correlation_id, retries, exception_message, exception_stack_id, custom_values_id,
                     due_date, repeat_cycle, end_date, max_iterations, create_time)
                VALUES
                    (:id, :revision, :jobKind, :category, :jobType, :jobHandlerType, :jobHandlerConfiguration,
                     :lockOwner, :lockExpirationTime, :isExclusive, :executionId, :processInstanceId,
                     :processDefinitionId, :elementId, :elementName, :scopeId, :subScopeId, :scopeType,
                     :scopeDefinitionId, :correlationId, :retries, :exceptionMessage, :exceptionStackId, :customValuesId,
                     :dueDate, :repeatCycle, :endDate, :maxIterations, :createTime)
                ON CONFLICT (id) DO UPDATE SET
                    revision = EXCLUDED.revision, job_kind = EXCLUDED.job_kind, category = EXCLUDED.category,
                    job_type = EXCLUDED.job_type, job_handler_type = EXCLUDED.job_handler_type,
                    job_handler_configuration = EXCLUDED.job_handler_configuration,
                    lock_owner = EXCLUDED.lock_owner, lock_expiration_time = EXCLUDED.lock_expiration_time,
                    is_exclusive = EXCLUDED.is_exclusive, execution_id = EXCLUDED.execution_id,
                    process_instance_id = EXCLUDED.process_instance_id,
                    process_definition_id = EXCLUDED.process_definition_id, element_id = EXCLUDED.element_id,
                    element_name = EXCLUDED.element_name, scope_id = EXCLUDED.scope_id,
                    sub_scope_id = EXCLUDED.sub_scope_id, scope_type = EXCLUDED.scope_type,
                    scope_definition_id = EXCLUDED.scope_definition_id, correlation_id = EXCLUDED.correlation_id,
                    retries = EXCLUDED.retries, exception_message = EXCLUDED.exception_message,
                    exception_stack_id = EXCLUDED.exception_stack_id, custom_values_id = EXCLUDED.custom_values_id,
                    due_date = EXCLUDED.due_date, repeat_cycle = EXCLUDED.repeat_cycle,
                    end_date = EXCLUDED.end_date, max_iterations = EXCLUDED.max_iterations,
                    create_time = EXCLUDED.create_time
                """)
                .param("id", entity.getId())
                .param(COL_REVISION, Math.max(entity.getRevision(), 1))
                .param("jobKind", jobKind())
                .param(COL_CATEGORY, entity.getCategory())
                .param("jobType", entity.getJobType())
                .param("jobHandlerType", entity.getJobHandlerType())
                .param("jobHandlerConfiguration", entity.getJobHandlerConfiguration())
                .param("lockOwner", lockOwner(entity))
                .param("lockExpirationTime", toTimestamp(lockExpirationTime(entity)))
                .param("isExclusive", entity.isExclusive())
                .param(PARAM_EXECUTION_ID, entity.getExecutionId())
                .param(PARAM_PROCESS_INSTANCE_ID, entity.getProcessInstanceId())
                .param("processDefinitionId", entity.getProcessDefinitionId())
                .param("elementId", entity.getElementId())
                .param("elementName", entity.getElementName())
                .param("scopeId", entity.getScopeId())
                .param("subScopeId", entity.getSubScopeId())
                .param("scopeType", entity.getScopeType())
                .param("scopeDefinitionId", entity.getScopeDefinitionId())
                .param(PARAM_CORRELATION_ID, entity.getCorrelationId())
                .param(COL_RETRIES, entity.getRetries())
                .param("exceptionMessage", entity.getExceptionMessage())
                .param("exceptionStackId", refId(entity.getExceptionByteArrayRef()))
                .param("customValuesId", refId(entity.getCustomValuesByteArrayRef()))
                .param("dueDate", toTimestamp(entity.getDuedate()))
                .param("repeatCycle", entity.getRepeat())
                .param("endDate", toTimestamp(entity.getEndDate()))
                .param("maxIterations", entity.getMaxIterations())
                .param("createTime", toTimestamp(entity.getCreateTime()))
                .update();
        session().cache(entityType(), entity.getId(), entity);
        session().registerFlush(entityType(), entity.getId(), entity, () -> update(entity));
    }

    /**
     * Writes a changed job back, checking its revision.
     *
     * @param entity the job
     * @return the job, at its new revision
     */
    public T update(T entity) {
        int rowsAffected = jdbcClient().sql("""
                UPDATE process_job SET
                    category = :category, job_type = :jobType, job_handler_type = :jobHandlerType,
                    job_handler_configuration = :jobHandlerConfiguration, lock_owner = :lockOwner,
                    lock_expiration_time = :lockExpirationTime, is_exclusive = :isExclusive,
                    execution_id = :executionId, process_instance_id = :processInstanceId,
                    process_definition_id = :processDefinitionId, element_id = :elementId,
                    element_name = :elementName, scope_id = :scopeId, sub_scope_id = :subScopeId,
                    scope_type = :scopeType, scope_definition_id = :scopeDefinitionId,
                    correlation_id = :correlationId, retries = :retries, exception_message = :exceptionMessage,
                    exception_stack_id = :exceptionStackId, custom_values_id = :customValuesId,
                    due_date = :dueDate, repeat_cycle = :repeatCycle, end_date = :endDate,
                    max_iterations = :maxIterations, create_time = :createTime, revision = revision + 1
                WHERE id = :id AND revision = :revision
                """)
                .param("id", entity.getId())
                .param(COL_REVISION, entity.getRevision())
                .param(COL_CATEGORY, entity.getCategory())
                .param("jobType", entity.getJobType())
                .param("jobHandlerType", entity.getJobHandlerType())
                .param("jobHandlerConfiguration", entity.getJobHandlerConfiguration())
                .param("lockOwner", lockOwner(entity))
                .param("lockExpirationTime", toTimestamp(lockExpirationTime(entity)))
                .param("isExclusive", entity.isExclusive())
                .param(PARAM_EXECUTION_ID, entity.getExecutionId())
                .param(PARAM_PROCESS_INSTANCE_ID, entity.getProcessInstanceId())
                .param("processDefinitionId", entity.getProcessDefinitionId())
                .param("elementId", entity.getElementId())
                .param("elementName", entity.getElementName())
                .param("scopeId", entity.getScopeId())
                .param("subScopeId", entity.getSubScopeId())
                .param("scopeType", entity.getScopeType())
                .param("scopeDefinitionId", entity.getScopeDefinitionId())
                .param(PARAM_CORRELATION_ID, entity.getCorrelationId())
                .param(COL_RETRIES, entity.getRetries())
                .param("exceptionMessage", entity.getExceptionMessage())
                .param("exceptionStackId", refId(entity.getExceptionByteArrayRef()))
                .param("customValuesId", refId(entity.getCustomValuesByteArrayRef()))
                .param("dueDate", toTimestamp(entity.getDuedate()))
                .param("repeatCycle", entity.getRepeat())
                .param("endDate", toTimestamp(entity.getEndDate()))
                .param("maxIterations", entity.getMaxIterations())
                .param("createTime", toTimestamp(entity.getCreateTime()))
                .update();
        if (rowsAffected == 0) {
            throw new FlowableOptimisticLockingException(
                    jobKind() + " job " + entity.getId() + " was updated by another transaction concurrently");
        }
        entity.setRevision(entity.getRevisionNext());
        session().cache(entityType(), entity.getId(), entity);
        return entity;
    }

    /**
     * Deletes the job with this id, if it's still of this kind.
     *
     * @param id the job's id
     */
    public void delete(String id) {
        // Scoped to this manager's own kind (see insert()'s comment): if the row was already
        // upserted to a different job_kind by a move that ran first in the same transaction, this
        // correctly becomes a no-op instead of deleting the row the move just produced.
        jdbcClient().sql("DELETE FROM process_job WHERE id = :id AND job_kind = :kind")
                .param("id", id)
                .param("kind", jobKind())
                .update();
        session().evict(entityType(), id);
    }

    /**
     * Deletes a job, if it's still of this kind.
     *
     * @param entity the job
     */
    public void delete(T entity) {
        delete(entity.getId());
    }

    /**
     * The jobs of this kind in an execution.
     *
     * @param executionId the execution
     * @return the jobs
     */
    public List<T> findJobsByExecutionId(String executionId) {
        return jdbcClient().sql(SELECT + " AND execution_id = :executionId")
                .param("kind", jobKind())
                .param(PARAM_EXECUTION_ID, executionId)
                .query(this::cacheOrMap)
                .list();
    }

    /**
     * The jobs of this kind in a process instance.
     *
     * @param processInstanceId the process instance
     * @return the jobs
     */
    public List<T> findJobsByProcessInstanceId(String processInstanceId) {
        return jdbcClient().sql(SELECT + " AND process_instance_id = :processInstanceId")
                .param("kind", jobKind())
                .param(PARAM_PROCESS_INSTANCE_ID, processInstanceId)
                .query(this::cacheOrMap)
                .list();
    }

    /**
     * The job of this kind with this correlation id.
     *
     * @param correlationId the correlation id
     * @return the job, or null
     */
    public T findJobByCorrelationId(String correlationId) {
        return jdbcClient().sql(SELECT + " AND correlation_id = :correlationId")
                .param("kind", jobKind())
                .param(PARAM_CORRELATION_ID, correlationId)
                .query(this::cacheOrMap)
                .optional()
                .orElse(null);
    }

    /**
     * Moves a deployment's jobs to a tenant: a no-op, as tenants aren't modeled.
     *
     * @param deploymentId the deployment
     * @param newTenantId the tenant
     */
    public void updateJobTenantIdForDeployment(String deploymentId, String newTenantId) {
        // no-op: tenants aren't modeled in this app.
    }

    /**
     * protected, not private: subclasses issuing their own queries beyond this base class's finders (e.g.
     * JobDataManagerImpl.findJobsToExecute) reuse this as their row mapper too.
     *
     * @param rs the result set, at a job's row
     * @param rowNum the row's number
     * @return the session's cached job with that id, or one mapped from the row
     * @throws SQLException when the row can't be read
     */
    protected T cacheOrMap(ResultSet rs, int rowNum) throws SQLException {
        String id = rs.getString("id");
        T cached = session().getCached(entityType(), id);
        if (cached != null) {
            return cached;
        }
        T mapped = mapRow(rs);
        session().cache(entityType(), id, mapped);
        session().registerFlush(entityType(), id, mapped, () -> update(mapped));
        return mapped;
    }

    private T mapRow(ResultSet rs) throws SQLException {
        T entity = newEntity();
        entity.setId(rs.getString("id"));
        entity.setRevision(rs.getInt(COL_REVISION));
        entity.setCategory(rs.getString(COL_CATEGORY));
        entity.setJobType(rs.getString("job_type"));
        entity.setJobHandlerType(rs.getString("job_handler_type"));
        entity.setJobHandlerConfiguration(rs.getString("job_handler_configuration"));
        setLockOwner(entity, rs.getString("lock_owner"));
        setLockExpirationTime(entity, fromTimestamp(rs.getTimestamp("lock_expiration_time")));
        entity.setExclusive(rs.getBoolean("is_exclusive"));
        entity.setExecutionId(rs.getString("execution_id"));
        entity.setProcessInstanceId(rs.getString("process_instance_id"));
        entity.setProcessDefinitionId(rs.getString("process_definition_id"));
        entity.setElementId(rs.getString("element_id"));
        entity.setElementName(rs.getString("element_name"));
        entity.setScopeId(rs.getString("scope_id"));
        entity.setSubScopeId(rs.getString("sub_scope_id"));
        entity.setScopeType(rs.getString("scope_type"));
        entity.setScopeDefinitionId(rs.getString("scope_definition_id"));
        entity.setCorrelationId(rs.getString("correlation_id"));
        entity.setRetries(rs.getInt(COL_RETRIES));
        entity.setExceptionMessage(rs.getString("exception_message"));
        entity.setExceptionByteArrayRef(ref(rs.getString("exception_stack_id")));
        entity.setCustomValuesByteArrayRef(ref(rs.getString("custom_values_id")));
        entity.setDuedate(fromTimestamp(rs.getTimestamp("due_date")));
        entity.setRepeat(rs.getString("repeat_cycle"));
        entity.setEndDate(fromTimestamp(rs.getTimestamp("end_date")));
        entity.setMaxIterations(rs.getInt("max_iterations"));
        entity.setCreateTime(fromTimestamp(rs.getTimestamp("create_time")));
        return entity;
    }

    /**
     * A job's stack trace and custom values live in process_bytearray (ByteArrayDataManagerImpl); the job row keeps
     * only their ids, as Flowable's own tables do.
     */
    private static String refId(ByteArrayRef ref) {
        return ref == null ? null : ref.getId();
    }

    private static ByteArrayRef ref(String id) {
        return id == null ? null : new ByteArrayRef(id, Context.getCommandContext().getCommandExecutor());
    }

    static Timestamp toTimestamp(Date date) {
        return date == null ? null : new Timestamp(date.getTime());
    }

    static Date fromTimestamp(Timestamp timestamp) {
        return timestamp == null ? null : new Date(timestamp.getTime());
    }
}
