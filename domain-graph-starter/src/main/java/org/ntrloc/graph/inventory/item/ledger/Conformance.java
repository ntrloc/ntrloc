/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.ledger;

/**
 * An item write's conclusion about its item's conformance (docs/ntrloc-schema-evolution-plan.md decision 13): the
 * structural revision the item is at after it, judged against schema revision `judgedAt`.
 */
public record Conformance(int revision, long judgedAt) {}
