/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import CheckboxTree from '@ntrloc/ui-controls/checkbox-tree/CheckboxTree'
import { selectUpward } from '@ntrloc/ui-controls/checkbox-tree/checkboxTreeSelection'
import { useUserGroupsViewModel } from './UserGroupsViewModel'
import { useChangesetChooser } from '../../../layout/useChangesetChooser'
import '../AccessPanels.css'
import './UserGroupsTab.css'

/**
 * Which groups a user is in: tick a group to add them, untick to remove them. Groups they're in through another group
 * show ticked but dimmed.
 */
function UserGroupsTab(props) {
  const vm = useUserGroupsViewModel(props)
  // Memberships change only in a changeset: while live, a click first asks for one.
  const chooser = useChangesetChooser('Groups')
  return (
    <user-groups-tab>
      {vm.error && <p className="user-dialog-message user-dialog-error">{vm.error}</p>}
      {chooser.chooser}
      <CheckboxTree
        nodes={vm.groupTree}
        selectedKeys={vm.directGroupKeys}
        onChange={(next) => vm.setDirectGroups(next, chooser.inChangesetOr)}
        selection={selectUpward}
      />
    </user-groups-tab>
  )
}

export default UserGroupsTab
