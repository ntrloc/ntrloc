/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

/**
 * The property has a value.
 *
 * @param propertyName the property, by name
 */
public record PropertyExistencePredicate(String propertyName) implements Predicate {}
