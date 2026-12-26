# org.ntrloc.graph.configuration.schema

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## PropertyUsage

### `PropertyUsage`

References: docs/ntrloc-schema-evolution-plan.md step 3.1

## SchemaChangeEvent

### `SchemaChangeEvent`

References: docs/ntrloc-schema-evolution-plan.md

## SchemaChangeListener

### `SchemaChangeListener`

Implemented by beans that need to react to schema changes. Actual registration happens via
Spring's @EventListener on the implementing method (see RegisterStore) rather than
SchemaService holding a list of listeners directly, since SchemaService's own dependents (like
RegisterStore) already depend on SchemaService -- a direct listener list would be
a circular constructor dependency.
