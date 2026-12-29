/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef } from 'react'
import { useLocation } from 'react-router-dom'
import { useCollapsiblePanel } from '@ntrloc/ui-controls/collapsible-panel/useCollapsiblePanel'
import { useProblems } from '../global/model/ProblemsModel'
import { useWorkspace } from '../global/viewmodel/useWorkspace'

/** The sidebar's state: the collapsible panel's, and the nav links' own. */
export function useSidebarViewModel() {
  const { locked, collapsed, floating, toggleLocked, onMouseEnter, onMouseLeave } = useCollapsiblePanel(true)

  // The Schema link goes back to the last schema path visited, since the selection is in the URL.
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
