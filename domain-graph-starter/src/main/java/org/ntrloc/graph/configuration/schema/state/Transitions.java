/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.state;

import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.state.TransitionStore.Subject;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Open transitions: a property set required on create or deprecated, or a perspective's minimum on create or maximum
 * going forward, opens one; the setting changing again ends it. Kept with each schema change.
 */
@Service
public class Transitions {

    private final TransitionStore store;

    /**
     * Creates the transitions.
     *
     * @param store the open transitions
     */
    public Transitions(TransitionStore store) {
        this.store = store;
    }

    /**
     * The open transitions, oldest first.
     *
     * @return the transitions
     */
    public List<TransitionStore.Open> open() {
        return store.open();
    }

    /**
     * Opens and ends transitions to match the schema's transitional settings.
     *
     * @param schema the schema
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void keepUp(AdminSchemaView schema) {
        Set<Subject> transitional = new HashSet<>();
        for (AdminPropertyDefinitionView property : schema.allProperties().values()) {
            if (property.usage().transitional()) transitional.add(Subject.property(property.id(), TransitionKind.valueOf(property.usage().name())));
        }
        for (AdminItemLinkPerspectiveView perspective : schema.allPerspectives().values()) {
            if (perspective.minimumOnCreate()) transitional.add(Subject.perspective(perspective.id(), TransitionKind.MINIMUM_ON_CREATE));
            if (perspective.maximumGoingForward()) transitional.add(Subject.perspective(perspective.id(), TransitionKind.MAXIMUM_GOING_FORWARD));
        }
        store.keepUp(transitional);
    }
}
