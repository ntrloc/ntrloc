/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.List;

/**
 * Why a mutation request was refused.
 *
 * @param errors what's wrong
 */
public record MutationErrorResponse(List<ValidationError> errors) {
}
