/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import java.util.List;
import java.util.UUID;

/** Reading a changeset's groups, for changeset code other than their one writer (ChangesetUserService). */
public interface ChangesetGroupStoreReader {

    /**
     * The changeset's groups and memberships: live's now, with the changeset's changes applied.
     *
     * @param changesetId the changeset
     * @return the view
     */
    ChangesetGroups view(UUID changesetId);

    /**
     * The changeset's group changes.
     *
     * @param changesetId the changeset
     * @return the changes
     */
    List<ChangesetGroupChange> groupChanges(UUID changesetId);

    /**
     * The changeset's membership changes.
     *
     * @param changesetId the changeset
     * @return the changes
     */
    List<ChangesetMembershipChange> membershipChanges(UUID changesetId);
}
