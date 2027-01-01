/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

import org.springframework.lang.Nullable;

/**
 * The item has a link, through the link of this name, that passes the predicate; with none, any such link. Inside it,
 * the subject is the link: property tests are of the link's own properties, and LinkedItemPredicate moves on to the
 * item at its far end. Everything in one LinkPredicate holds for the same link.
 *
 * @param link the link, by name, on the item's type
 * @param predicate what the link must pass; null for any link
 */
public record LinkPredicate(String link, @Nullable Predicate predicate) implements Predicate {}
