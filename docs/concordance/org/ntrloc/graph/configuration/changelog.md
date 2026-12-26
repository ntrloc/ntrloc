# org.ntrloc.graph.configuration.changelog

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## ChangeEntries

### `ChangeEntries`

References: docs/ntrloc-system-model-notes.md §13.6

## ChangeLog

### `ChangeLog`

References: docs/ntrloc-system-model-notes.md §13.6

### `ChangeLog#appendSchemaChange(long, String, String, Collection, Map, Map)`

References: docs/ntrloc-schema-evolution-plan.md step 1.2

## ChangeLogRetention

### `ChangeLogRetention`

How long the live changelog keeps entries (docs/ntrloc-system-model-notes.md §13.6), set from the
Operations screen; with nothing set, it keeps everything. Pruning runs hourly on the cluster's leader.

It never removes an entry an open draft may still need: anything after the earliest open draft's
starting position. That makes this the one live-side job that reads the draft table -- a maintenance
job, not a live write, so a fault here can only keep too much or prune what a draft wanted; it can't
hold up or break a change to live (§13.1).

## ChangeLogRetentionController

### `ChangeLogRetentionController`

References: docs/ntrloc-system-model-notes.md §13.6, docs/ntrloc-drafts-plan.md step 2.2
