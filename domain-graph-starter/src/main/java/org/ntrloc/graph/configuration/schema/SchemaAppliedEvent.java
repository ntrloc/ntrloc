/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

import java.util.Set;
import java.util.UUID;

/**
 * Published (as a Spring application event) on the node that applied a batch of schema mutations, after
 * the transaction has committed and the schema cache has been rebuilt -- so a listener reads the new
 * schema. Other nodes don't get it: whatever a listener writes reaches them through its own channels.
 *
 * @param restructured the item types, traits and link types whose structural definitions changed (new ones among them)
 */
public record SchemaAppliedEvent(Set<UUID> restructured) {}
