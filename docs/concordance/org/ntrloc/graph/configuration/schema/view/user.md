# org.ntrloc.graph.configuration.schema.view.user

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## CreateSchemaView

### `CreateSchemaView`

References: docs/ntrloc-schema-evolution-plan.md step 5.4

## ProjectionSchemaView

### `ProjectionSchemaView`

What may appear on what the caller can read (GET /api/schema/projection; docs/ntrloc-schema-evolution-plan.md step
5.4, decisions 26-29, 35): only the item types, properties and links their roles let them read, by name -- no ids,
nor how the schema is put together. A property's cardinality is the widest any revision in use gives it; a
deprecated property is here while some item still holds it. Every consumer gets the same, however it reads.
schemaRevision: the schema revision it's at.
