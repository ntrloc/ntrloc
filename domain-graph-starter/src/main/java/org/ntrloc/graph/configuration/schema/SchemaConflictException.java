/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

/**
 * The schema no longer matches what a mutation batch expected it to be (see ExpectItemDefinitionMutation) -- someone
 * else changed it first. Reported as 409, not 400: the request was valid, it's just out of date.
 */
public class SchemaConflictException extends RuntimeException {

    /**
     * Creates the exception.
     *
     * @param message what conflicts
     */
    public SchemaConflictException(String message) {
        super(message);
    }
}
