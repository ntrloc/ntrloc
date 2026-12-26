/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

/**
 * An item write's conclusion about its item's conformance: the structural revision the item is at after it, judged
 * against schema revision {@code judgedAt}.
 *
 * @param revision the structural revision
 * @param judgedAt the schema revision it was judged against
 */
public record Conformance(int revision, long judgedAt) {}
