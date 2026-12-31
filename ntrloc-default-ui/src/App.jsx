/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { Route, Routes } from 'react-router-dom'
import { WorkspaceProvider } from './global/viewmodel/WorkspaceContext'
import LayoutView from './layout/LayoutView'
import SearchCanvasView from './views/search-canvas/SearchCanvasView'

/**
 * The default UI: what a domain's users work in, when the domain has no UI of its own (one that has mounts it at /ui
 * instead). Its pages come as they're built.
 */
function App() {
  return (
    <WorkspaceProvider>
      <LayoutView>
        <Routes>
          <Route path="/" element={<SearchCanvasView />} />
          <Route path="*" element={<p className="layout-not-found">There's no page here.</p>} />
        </Routes>
      </LayoutView>
    </WorkspaceProvider>
  )
}

export default App
