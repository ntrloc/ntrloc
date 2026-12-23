/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import WorkspaceSwitch from './WorkspaceSwitch'
import UserMenu from './UserMenu'
import './Navbar.css'

function Navbar() {
  const { inChangeset, inSandbox } = useWorkspace()
  return (
    <layout-navbar role="banner" data-draft={inChangeset || inSandbox || undefined}>
      <span className="navbar-brand">ntrloc Admin</span>
      <navbar-actions>
        <WorkspaceSwitch />
        <UserMenu />
      </navbar-actions>
    </layout-navbar>
  )
}

export default Navbar
