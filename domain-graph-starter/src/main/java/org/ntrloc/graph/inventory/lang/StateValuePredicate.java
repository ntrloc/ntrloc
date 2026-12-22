package org.ntrloc.graph.inventory.lang;

// Both names are resolved to the schema's stable ids at query time (RegisterStore.
// translatePredicate) -- same rule as PropertyValuePredicate's propertyName: a state machine or
// state can be renamed without breaking a saved/reused predicate.
public record StateValuePredicate(String stateMachineName, String stateName) implements Predicate {}
