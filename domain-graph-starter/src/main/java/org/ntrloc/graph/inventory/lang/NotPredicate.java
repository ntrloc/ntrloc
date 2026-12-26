/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

/**
 * The predicate doesn't hold.
 *
 * @param predicate the predicate
 */
public record NotPredicate(Predicate predicate) implements Predicate {}