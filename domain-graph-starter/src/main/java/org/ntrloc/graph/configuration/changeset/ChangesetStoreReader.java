/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reading the changeset registry (table changeset). */
public interface ChangesetStoreReader {

    /**
     * A changeset.
     *
     * @param id the changeset
     * @return the changeset, or empty
     */
    Optional<ChangesetRecord> find(UUID id);

    /**
     * Every open changeset.
     *
     * @return the changesets
     */
    List<ChangesetRecord> listOpen();

    /**
     * An element's version in the changeset; empty when the changeset hasn't changed it.
     *
     * @param changesetId the changeset
     * @param elementKey the element
     * @return the version, or empty
     */
    java.util.OptionalLong elementVersion(UUID changesetId, String elementKey);

    /**
     * Every element the changeset has changed, with its version.
     *
     * @param changesetId the changeset
     * @return the versions, by element
     */
    java.util.Map<String, Long> elementVersions(UUID changesetId);
}
