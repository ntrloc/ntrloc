/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.engine;

import org.flowable.engine.impl.ModelQueryImpl;
import org.flowable.engine.impl.persistence.entity.ModelEntity;
import org.flowable.engine.impl.persistence.entity.ModelEntityImpl;
import org.flowable.engine.impl.persistence.entity.data.ModelDataManager;
import org.flowable.engine.repository.Model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Models: always none. Nothing here creates one, but deleting a deployment asks for them. */
public class ModelDataManagerImpl extends AbstractProcessDataManager implements ModelDataManager {

    /** Creates the data manager. */
    public ModelDataManagerImpl() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public ModelEntity create() {
        return new ModelEntityImpl();
    }

    @Override
    public ModelEntity findById(String id) {
        return null;
    }

    @Override
    public void insert(ModelEntity entity) {
        throw new UnsupportedOperationException("Models are never created in this app");
    }

    @Override
    public ModelEntity update(ModelEntity entity) {
        throw new UnsupportedOperationException("Models are never created in this app");
    }

    @Override
    public void delete(String id) {
        // no-op: nothing to delete, see class comment.
    }

    @Override
    public void delete(ModelEntity entity) {
        // no-op: nothing to delete, see class comment.
    }

    // The actual load-bearing method -- deleteDeployment()'s updateRelatedModels() calls this
    // unconditionally for every deployment being deleted.
    @Override
    public List<Model> findModelsByQueryCriteria(ModelQueryImpl modelQuery) {
        return new ArrayList<>();
    }

    @Override
    public long findModelCountByQueryCriteria(ModelQueryImpl modelQuery) {
        return 0;
    }

    @Override
    public List<Model> findModelsByNativeQuery(Map<String, Object> parameterMap) {
        return new ArrayList<>();
    }

    @Override
    public long findModelCountByNativeQuery(Map<String, Object> parameterMap) {
        return 0;
    }
}
