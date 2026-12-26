/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Published (as a Spring application event) inside the transaction applying a batch of schema mutations,
 * after the last of them, with the schema before the batch and as the batch leaves it. A listener refuses the
 * batch by saying why (refuse); when any has, nothing is applied and the refusal names every reason. Whatever a
 * listener reads in that transaction sees the batch's changes.
 *
 * @param before the schema before the batch
 * @param schema the schema as the batch leaves it
 * @param refusals the reasons listeners refused it
 */
public record SchemaApplyingEvent(AdminSchemaView before, AdminSchemaView schema, List<String> refusals) {

    /**
     * An event no listener has refused yet.
     *
     * @param before the schema before the batch
     * @param schema the schema as the batch leaves it
     */
    public SchemaApplyingEvent(AdminSchemaView before, AdminSchemaView schema) {
        this(before, schema, new ArrayList<>());
    }

    /**
     * Refuses the batch.
     *
     * @param reason why
     */
    public void refuse(String reason) {
        refusals.add(reason);
    }

    /**
     * Every property the batch removes, by id, as it was before.
     *
     * @return the properties, by id
     */
    public Map<UUID, AdminPropertyDefinitionView> removedProperties() {
        Map<UUID, AdminPropertyDefinitionView> removed = new HashMap<>(before.allProperties());
        removed.keySet().removeAll(schema.allProperties().keySet());
        return removed;
    }
}
