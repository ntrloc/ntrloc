# org.ntrloc.graph.inventory.item (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## ItemStateChangeLedgerIntegrationTest

### `ItemStateChangeLedgerIntegrationTest`

A state change is ledger-backed -- it's an ItemUpdateEntry with only its stateChanges facet
populated, staged/committed through the same LedgerRegisterCoordinator every other mutation uses,
not a direct, unaudited register UPDATE. This covers that write path specifically -- read-side
behavior (projectOne reflecting the new state, StateValuePredicate filtering, state facets) is
already covered by ItemProjectionEngineIntegrationTest and unaffected. The real
transition entry points (ItemWriteService.startStateMachine / executeTransition) are covered end to
end by StateMachineExecutionIntegrationTest; here we drive the coordinator directly so the write
path is tested in isolation from START-pseudostate wiring and permission checks.

## RegisterProvenanceIntegrationTest

### `RegisterProvenanceIntegrationTest`

Proves the register-side provenance semantics Part E of docs/ntrloc-principal-enforcement-plan.md
decided on, for both items and links: createdDate/createdBy are set once, from the entry that
first creates the row, and never change again no matter how many updates follow; updatedDate/
updatedBy are null until the first real update -- an item/link that's only ever been created
has no "updated" at all, not an updated equal to its own creation -- then always reflect the
most recent one. This is the one behavior the user explicitly required test coverage for --
not optional, called out by name in that doc's Part E section.

Goes through LedgerRegisterCoordinator.prepare/commit directly (not through MutationRequestProcessor)
and reads back via ItemProjectionEngine.projectOne, one level below ItemReadService. Asserts
against createdByUserId/updatedByUserId (the raw UUID ItemProjectionEngine populates), not createdBy/updatedBy (the resolved UserInfo
ProjectedUserInfoEnricher fills in afterward, at the ItemReadService layer this test
deliberately bypasses) -- see ProjectedItem's own comment for why those are two different
fields. createdDate/updatedDate are read straight off the register row, never recomputed, so
asserting against them is asserting against the actual persisted columns.
