/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import java.util.UUID;

/**
 * A controlled list that exists already.
 *
 * @param listId the controlled list
 */
public record ExistingControlledListReference(UUID listId) implements ControlledListReference {
}
