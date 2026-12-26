/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

/**
 * Both names are resolved to the schema's stable ids at query time (RegisterStore. translatePredicate) -- same rule as
 * PropertyValuePredicate's propertyName: a state machine or state can be renamed without breaking a saved/reused
 * predicate.
 *
 * @param stateMachineName the state machine, by name
 * @param stateName the state the item must be in, by name
 */
public record StateValuePredicate(String stateMachineName, String stateName) implements Predicate {}
