/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

/**
 * A controlled list created earlier in the request, by its refId.
 *
 * @param refId its refId
 */
public record NewControlledListReference(String refId) implements ControlledListReference {
}
