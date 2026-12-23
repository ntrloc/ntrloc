/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef } from 'react'
import { useLocation } from 'react-router-dom'
import { useCollapsiblePanel } from '../controls/collapsible-panel/useCollapsiblePanel'
import { useProblems } from '../global/model/ProblemsModel'
import { useWorkspace } from '../global/viewmodel/useWorkspace'

// Owns the sidebar's own interaction state, kept out of Sidebar.jsx itself for the same
// view/view-model split used elsewhere. The locked/collapsed/floating state machine itself now
// lives in useCollapsiblePanel (shared with any other CollapsiblePanel usage) -- this composes
// that plus the nav-specific bits (schemaPath/isSchemaActive) that don't belong in a generic
// control.
export function useSidebarViewModel() {
  const { locked, collapsed, floating, toggleLocked, onMouseEnter, onMouseLeave } = useCollapsiblePanel(true)

  // The schema editor's own selection (which item type/trait is open) lives in the URL as real
  // sub-routes (/schema/item-types/:id, /schema/traits/:id) so browser back/forward can walk
  // through it -- see SchemaViewModel's own comment. That means the "Schema" nav link can't just
  // point at a hardcoded "/schema": remembering the last /schema/... path visited is what lets
  // switching away to Search and back still restore whatever was selected there.
  const location = useLocation()
  const lastSchemaPathRef = useRef('/schema')
  useEffect(() => {
    if (location.pathname.startsWith('/schema')) {
      lastSchemaPathRef.current = location.pathname
    }
  }, [location.pathname])

  // How many problems the server has now, on the Operations entry, so an admin anywhere knows to look there. Alerts
  // only: a notice (a peer down for maintenance) is worth seeing there, not worth a count that asks for action.
  const { isAdmin } = useWorkspace()
  const { problems } = useProblems({ enabled: isAdmin })

  return {
    locked,
    collapsed,
    floating,
    toggleLocked,
    onMouseEnter,
    onMouseLeave,
    schemaPath: lastSchemaPathRef.current,
    isSchemaActive: location.pathname.startsWith('/schema'),
    problemCount: isAdmin ? problems.filter((p) => p.severity !== 'NOTICE').length : 0,
  }
}
