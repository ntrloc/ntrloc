/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import CheckboxTree from '@ntrloc/ui-controls/checkbox-tree/CheckboxTree'
import { selectOneUpward } from '@ntrloc/ui-controls/checkbox-tree/checkboxTreeSelection'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Input from '@ntrloc/ui-controls/input/Input'
import OptionList from '@ntrloc/ui-controls/option-list/OptionList'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import { useState } from 'react'
import { useGrantChanges } from '../permissions/useGrantChanges'
import AddGroupDialog from './AddGroupDialog'
import { useGroupOverviewViewModel } from './GroupOverviewViewModel'
import ReconcileItems from './ReconcileItems'
import { useGroupReconcile } from './useGroupReconcile'
import { useChangesetChooser } from '../../../layout/useChangesetChooser'
import '../AccessPanels.css'
import './GroupOverviewTab.css'

/**
 * A group's name and the group it sits under (left), and its direct members (right). 'everyone' is fixed: it can't be
 * renamed or moved, and every user is in it. Add group makes a new group under this one. In a draft, what live has put
 * in question shows beside the field it's about.
 */
function GroupOverviewTab(props) {
  const vm = useGroupOverviewViewModel(props)
  const [adding, setAdding] = useState(false)
  const groupChanges = useGrantChanges().groups
  const reconcile = useGroupReconcile()
  // Groups change only in a changeset: while live, each change first asks for one.
  const chooser = useChangesetChooser('Groups')
  const change = groupChanges.groupChange(vm.group.id) ?? { groupId: vm.group.id, version: vm.group.version }
  const items = (field) => (
    <ReconcileItems
      reasons={groupChanges.reasonsFor(vm.group.id, field)}
      working={reconcile.working}
      onChoose={(reason, choice) => void reconcile.chooseForGroup(change, reason, choice)}
    />
  )
  const membershipItems = groupChanges.membershipReasons(vm.group.id)

  return (
    <group-overview>
      <group-overview-fields>
        {items(null)}
        <Input name="Name" editable={vm.editing} value={vm.name} onChange={(e) => vm.setName(e.target.value)} />
        {items('name')}
        {vm.isEveryone ? (
          <p className="access-muted">The top-level group: every user is in it, and every other group sits below it.</p>
        ) : (
          <PopoverButton name="Parent group" summary={vm.parentName} editable={vm.editing}>
            {({ close }) => (
              <CheckboxTree
                nodes={vm.parentTree}
                selectedKeys={vm.parentKeys}
                onChange={(next) => {
                  vm.setParent(next)
                  close()
                }}
                selection={selectOneUpward}
              />
            )}
          </PopoverButton>
        )}
        {items('parent')}
        {reconcile.error && <p className="group-overview-message group-overview-error">{reconcile.error}</p>}
        <group-overview-actions>
          {vm.editing && (
            <>
              <Button variant="ghost-secondary" onClick={vm.cancelEdit}>
                Cancel
              </Button>
              <Button variant="secondary" disabled={Boolean(vm.nameError)} onClick={() => void vm.save()}>
                Save
              </Button>
            </>
          )}
          {!vm.editing && vm.canEdit && (
            <Button variant="ghost-secondary" icon="edit" onClick={() => chooser.inChangesetOr(vm.startEdit)}>
              Edit
            </Button>
          )}
          {!vm.editing && (
            <Button variant="ghost-secondary" icon="plus" onClick={() => chooser.inChangesetOr(() => setAdding(true))}>
              Add group
            </Button>
          )}
        </group-overview-actions>
        {adding && (
          <AddGroupDialog parent={props.detail.group} onCancel={() => setAdding(false)} onCreated={props.onCreated} />
        )}
        {chooser.chooser}
        {vm.nameError && <p className="group-overview-message">{vm.nameError}</p>}
        {vm.error && <p className="group-overview-message group-overview-error">{vm.error}</p>}
      </group-overview-fields>

      <section className="access-panel">
        <header>
          <h3>Members</h3>
          {vm.canEdit && vm.joinableUsers.length > 0 && !chooser.inChangeset && (
            <Button variant="ghost-secondary" onClick={() => chooser.inChangesetOr(() => {})}>
              Add member
            </Button>
          )}
          {vm.canEdit && vm.joinableUsers.length > 0 && chooser.inChangeset && (
            <PopoverButton summary="Add member">
              {({ close }) => (
                <OptionList
                  options={vm.joinableUsers.map((u) => ({ value: u.id, label: u.displayName }))}
                  value={null}
                  onChange={(userId) => {
                    close()
                    void vm.addMember(userId)
                  }}
                />
              )}
            </PopoverButton>
          )}
        </header>
        {membershipItems.map(({ change, reason }) => (
          <ReconcileItems
            key={`${change.userId}-${reason.kind}`}
            reasons={[reason]}
            working={reconcile.working}
            onChoose={(_, choice) => void reconcile.chooseForMembership(change, choice)}
          />
        ))}
        {vm.members.length === 0 && membershipItems.length === 0 ? (
          <p className="access-muted">No members.</p>
        ) : (
          <ul className="access-rows">
            {vm.members.map((member) => (
              <li key={member.id}>
                <span className="access-row-main">
                  <span>{member.displayName}</span>
                  <span className="access-muted">{member.email}</span>
                </span>
                {vm.canEdit && (
                  <IconButton icon="x" label={`Remove ${member.displayName}`} onClick={() => chooser.inChangesetOr(() => void vm.removeMember(member.id))} />
                )}
              </li>
            ))}
          </ul>
        )}
      </section>
    </group-overview>
  )
}

export default GroupOverviewTab
