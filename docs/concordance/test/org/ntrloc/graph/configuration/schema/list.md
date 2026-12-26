# org.ntrloc.graph.configuration.schema.list (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## ControlledListServiceIntegrationTest

### `ControlledListServiceIntegrationTest#addValues_withADuplicateValue_throws()`

--- addValues' own value/label invariants ---

replaceValues (UpdateControlledListMutation, the admin-UI's own "replace" flow) delegates
straight to addValues after its own DELETE, so these only need covering through addValues
itself -- there's no separate code path to duplicate coverage for.
