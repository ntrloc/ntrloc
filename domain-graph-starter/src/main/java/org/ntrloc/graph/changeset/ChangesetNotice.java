package org.ntrloc.graph.changeset;

import org.ntrloc.graph.db.partition.changelog.ChangeEntries;

/**
 * A live change a changeset is told about (docs/ntrloc-system-model-notes.md §13.6): the latest change to one
 * element since the changeset started, or since it was last acknowledged, and how many there were.
 */
public record ChangesetNotice(ChangeEntries.Entry latest, int changes) {}
