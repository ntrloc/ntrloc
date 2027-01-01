/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

/**
 * Inside a LinkPredicate: the item at the link's far end passes the predicate. Inside it, the subject is that item
 * again: its properties, its states, and its own links.
 *
 * @param predicate what the linked item must pass
 */
public record LinkedItemPredicate(Predicate predicate) implements Predicate {}
