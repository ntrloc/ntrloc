/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import java.util.UUID;

/**
 * Each binary type's own register table, holding its binaries' known properties. The binary register owns these
 * tables; {@link BinaryTypeRegistrar} asks for one when it registers a type.
 */
public interface BinaryTypeTables {

    /**
     * Creates the type's table if it doesn't exist yet.
     *
     * @param binaryTypeId the binary type
     */
    void ensureTableFor(UUID binaryTypeId);
}
