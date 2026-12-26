/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { createContext, useContext } from 'react'

/** See WorkspaceProvider (WorkspaceContext.jsx), which supplies this. */
export const WorkspaceContext = createContext(null)

export function useWorkspace() {
  const context = useContext(WorkspaceContext)
  if (!context) throw new Error('useWorkspace must be used inside WorkspaceProvider')
  return context
}
