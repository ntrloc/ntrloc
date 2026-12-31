/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Select from '@ntrloc/ui-controls/select/Select'
import { useLayoutViewModel } from './LayoutViewModel'
import UserMenuView from './UserMenuView'
import './LayoutView.css'

/**
 * The page: a header naming the system and its environment, where the tab works (live, or a sandbox the user can work in: chosen only when
 * there's one, and not while a change is pending), and who's signed in, as a menu (UserMenuView), over the content.
 */
function LayoutView({ children }) {
  const vm = useLayoutViewModel()
  const { workspace } = vm
  return (
    <layout-view>
      <layout-header>
        {vm.system && (
          <layout-system>
            <span className="layout-domain">{vm.system.name}</span>
            <span className="layout-environment">{vm.system.environment}</span>
          </layout-system>
        )}
        <layout-user>
          {workspace.sandboxes.length > 0 && (
            <span title={workspace.locked ? 'Save or discard your changes first' : undefined}>
              <Select
                value={workspace.sandboxId ?? ''}
                onChange={(e) => workspace.choose(e.target.value)}
                disabled={workspace.locked}
                aria-label="Workspace"
              >
                <option value="">Live</option>
                {workspace.sandboxes.map((s) => (
                  <option key={s.id} value={s.id}>
                    Sandbox: {s.name}
                  </option>
                ))}
              </Select>
            </span>
          )}
          <UserMenuView me={vm.me} users={vm.users} filter={vm.filter} setFilter={vm.setFilter} loadUsers={vm.loadUsers} workspace={workspace} />
        </layout-user>
      </layout-header>
      <layout-content>{children}</layout-content>
    </layout-view>
  )
}

export default LayoutView
