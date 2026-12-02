package org.ntrloc.graph.db.partition.schema.event;

import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;

/**
 * Published (as a Spring application event) inside the transaction applying a batch of schema mutations,
 * after the last of them, with the schema as the batch leaves it. A listener that throws refuses the whole
 * batch: nothing is applied. Whatever a listener reads in that transaction sees the batch's changes.
 */
public record SchemaApplyingEvent(AdminSchemaView schema) {}
