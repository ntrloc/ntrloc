# ntrloc-admin-ui/src/views/schema/controlled-list

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## ControlledListDetailViewModel.js

### `ControlledListDetailViewModel.js#useControlledListDetailViewModel`

A controlled list as its detail view shows and edits it: what the schema says about it, its values
(loaded on their own, as they aren't part of the schema), and the properties that use it. Its pending
edits live in `controlledListViewModels` (one per list, kept by SchemaViewModel), held until Save as
an item type's are. `navigation` ({ selectControlledList, closeControlledList }) moves on once a
draft is saved or discarded, or once a list is deleted.
