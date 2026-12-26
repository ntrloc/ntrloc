# ntrloc-admin-ui/src/views/schema/trait

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## TraitDetailViewModel.js

### `TraitDetailViewModel.js#useTraitDetailViewModel`

The trait as it should currently be shown and edited: saved data from the schema models with this
trait's pending edits laid over it -- the same editing an item type has, apart from the fields only
an item type has (parent type, traits, display label, abstract). Its pending edits live in
`traitViewModels` (one per trait, kept by SchemaViewModel), so they survive browsing.
`navigation` ({ selectTrait, closeTrait }) moves on once a draft is saved or discarded, or once a
trait is deleted.
