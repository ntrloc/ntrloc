/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import java.util.UUID;

/**
 * Each binary link type's own register table, holding its links' properties. The link register owns these tables;
 * {@link BinaryTypeRegistrar} asks for one when it registers a link type.
 */
public interface BinaryLinkTables {

    /**
     * Creates the link type's table if it doesn't exist yet.
     *
     * @param linkTypeId the link type
     */
    void ensureTableFor(UUID linkTypeId);
}
