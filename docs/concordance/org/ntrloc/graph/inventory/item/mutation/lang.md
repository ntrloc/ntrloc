# org.ntrloc.graph.inventory.item.mutation.lang

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## BinaryLinkMutation

### ``

References: docs/ntrloc-binary-space-plan.md §5.3

## CommitResponse

### `CommitResponse`

Deliberately minimal, unlike MutationResponse -- confirming a previously-prepared transaction
doesn't have the in-memory item/link results process() had on hand; commit() itself is "resumable
from just transactionId" (see LedgerRegisterCoordinator's own doc comment) and doesn't need them
either. Reconstructing a full item/link result list here would mean re-deriving it from the
ledger's stored entries, which nothing currently needs -- left for later if a caller actually
wants it back.

## ItemLinkCreateMutation

### `ItemLinkCreateMutation`

References: docs/ntrloc-schema-evolution-plan.md step 5.4

## MutationRequest

### `MutationRequest`

commit defaults to true (null treated as true, see MutationRequestProcessor.process) --
preserves existing behavior for every caller built before this field existed. commit=false
prepares the transaction (durably, in its own database transaction -- see
LedgerRegisterCoordinatorImpl's REQUIRES_NEW) and returns its id without confirming it; a later
call to the commit endpoint with that transactionId finishes it.
binaryLinks: item–binary link changes (docs/ntrloc-binary-space-plan.md §5.3), after the items they may refer to.

## MutationValidationResponse

### `MutationValidationResponse`

References: docs/ntrloc-conformance-discussion-notes.md §50, docs/ntrloc-roles-plan.md E.1
