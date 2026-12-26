/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import LayoutView from './layout/LayoutView'
import { WorkspaceProvider } from './global/viewmodel/WorkspaceContext'
import SearchView from './views/search/SearchView'
import SchemaView from './views/schema/SchemaView'
import AccessView from './views/access/AccessView'
import SecurityView from './views/security/SecurityView'
import OperationsView from './views/operations/OperationsView'
import AccountView from './views/account/AccountView'
import InventoryView from './views/inventory/InventoryView'
import PeeringView from './views/peering/PeeringView'
import './App.css'

/**
 * Mounts a view the first time it's visited, then keeps it mounted and only hides it, so its state (open panes, the
 * selected item type) survives navigating away.
 */
function ViewGate({ active, children }) {
  const everActive = useRef(false)
  everActive.current ||= active

  return <view-gate data-active={active || undefined}>{everActive.current ? children : null}</view-gate>
}

function App({ extensions = [] }) {
  const location = useLocation()
  const navigate = useNavigate()

  // Replaces <Navigate to="/search" replace /> from the old <Routes>-based setup -- "/" isn't a
  // view of its own, just a redirect to "/search".
  useEffect(() => {
    if (location.pathname === '/') void navigate('/search', { replace: true })
  }, [location.pathname, navigate])

  const path = location.pathname

  return (
    <WorkspaceProvider>
      <LayoutView extensions={extensions}>
        <ViewGate active={path === '/' || path === '/search'}>
          <SearchView />
        </ViewGate>
        <ViewGate active={path === '/inventory'}>
          <InventoryView />
        </ViewGate>
        <ViewGate active={path.startsWith('/schema')}>
          <SchemaView />
        </ViewGate>
        <ViewGate active={path.startsWith('/access')}>
          <AccessView />
        </ViewGate>
        <ViewGate active={path.startsWith('/security')}>
          <SecurityView />
        </ViewGate>
        <ViewGate active={path.startsWith('/operations')}>
          <OperationsView />
        </ViewGate>
        <ViewGate active={path === '/peering'}>
          <PeeringView />
        </ViewGate>
        <ViewGate active={path === '/account'}>
          <AccountView />
        </ViewGate>
        {extensions.map(({ navPath, Component }) => (
          <ViewGate key={navPath} active={path === navPath}>
            <Component />
          </ViewGate>
        ))}
      </LayoutView>
    </WorkspaceProvider>
  )
}

export default App
