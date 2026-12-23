/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

/** Reads the binary type registry. Internal: callers use {@link BinarySchemaService}. */
interface BinarySchemaStoreReader {

    BinarySchema load();
}
