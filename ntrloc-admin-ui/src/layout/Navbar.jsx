/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchBranding } from '../global/delegate/BrandingDelegate'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import WorkspaceSwitch from './WorkspaceSwitch'
import UserMenu from './UserMenu'
import './Navbar.css'

/** The bar across the top: which system and environment this is, where the admin works, and who's signed in. */
function Navbar() {
  const { inChangeset, inSandbox } = useWorkspace()
  const [system, setSystem] = useState(null)
  useEffect(() => {
    fetchBranding().then(setSystem, () => setSystem(null))
  }, [])
  return (
    <layout-navbar role="banner" data-draft={inChangeset || inSandbox || undefined}>
      {system && (
        <navbar-system>
          <span className="navbar-brand">{system.name}</span>
          <span className="navbar-environment">{system.environment}</span>
        </navbar-system>
      )}
      <navbar-actions>
        <WorkspaceSwitch />
        <UserMenu />
      </navbar-actions>
    </layout-navbar>
  )
}

export default Navbar
