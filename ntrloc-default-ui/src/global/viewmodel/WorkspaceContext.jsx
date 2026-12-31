/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import { fetchSandboxes } from '../delegate/WorkspaceDelegate'
import { setActingFor, useActingFor } from './actingFor'

const WorkspaceContext = createContext(null)
const SANDBOX_KEY = 'ntrloc-sandbox'

function storedSandbox() {
  try {
    return sessionStorage.getItem(SANDBOX_KEY)
  } catch {
    return null
  }
}

function storeSandbox(id) {
  try {
    if (id) sessionStorage.setItem(SANDBOX_KEY, id)
    else sessionStorage.removeItem(SANDBOX_KEY)
  } catch {
    // Storage blocked: the choice just won't outlast the page.
  }
}

/**
 * Where this tab works, and as whom: live (sandboxId null) or one of the sandboxes the user can work in, read through
 * it; and the user an admin acts as (actingFor, null for themselves). Both kept for the tab, across reloads. `key`
 * changes with either: what's read again when it does. `locked`: while the canvas has a change pending, which belongs
 * to where and as whom it was made, neither can change (setLocked, the canvas's).
 */
export function WorkspaceProvider({ children }) {
  const [sandboxes, setSandboxes] = useState([])
  const [sandboxId, setSandboxId] = useState(storedSandbox)
  const [locked, setLocked] = useState(false)
  const actingFor = useActingFor()

  // The sandboxes whoever the tab acts as can work in; one they can't drops back to live.
  useEffect(() => {
    let current = true
    const keep = (found) => {
      if (!current) return
      setSandboxes(found)
      setSandboxId((id) => {
        const kept = found.some((s) => s.id === id) ? id : null
        storeSandbox(kept)
        return kept
      })
    }
    fetchSandboxes()
      .then(keep)
      .catch(() => keep([]))
    return () => {
      current = false
    }
  }, [actingFor?.id])

  const choose = useCallback(
    (id) => {
      if (locked) return
      setSandboxId(id || null)
      storeSandbox(id || null)
    },
    [locked],
  )

  const value = useMemo(
    () => ({
      sandboxes,
      sandboxId,
      sandboxName: sandboxes.find((s) => s.id === sandboxId)?.name ?? null,
      choose,
      actingFor,
      actAs: (user) => !locked && setActingFor(user),
      key: `${sandboxId ?? 'live'}|${actingFor?.id ?? 'self'}`,
      locked,
      setLocked,
    }),
    [sandboxes, sandboxId, choose, actingFor, locked],
  )
  return <WorkspaceContext.Provider value={value}>{children}</WorkspaceContext.Provider>
}

/** This tab's workspace (WorkspaceProvider). */
export function useWorkspace() {
  return useContext(WorkspaceContext)
}
