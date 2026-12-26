/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang.predicate;

import org.ntrloc.graph.configuration.access.lang.Context;

/**
 * The value is there.
 *
 * @param subject what it reads; inherited when absent
 */
public record ExistsPredicate(Context subject) implements PresencePredicate {
}
