/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

/**
 * A bean reacting to schema changes, through an @EventListener method: a listener list on SchemaService would be a
 * circular dependency.
 */
public interface SchemaChangeListener {

    /**
     * Called for each schema change that commits.
     *
     * @param event the change
     */
    void onSchemaChange(SchemaChangeEvent event);
}
