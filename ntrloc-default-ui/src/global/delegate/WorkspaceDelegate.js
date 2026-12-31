/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBehalfOfHeaders } from '../viewmodel/actingFor'

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

/**
 * Where a read is sent: live's API (/api/{path}), or a sandbox's (/api/sandbox/{id}/{path}), which reads through it.
 * A sandbox id reaches the URL only once checked to be what the server issues.
 */
export function workspaceAddress(sandboxId, path) {
  if (!sandboxId) return `/api/${path}`
  if (!UUID.test(sandboxId)) throw new Error('Not a valid sandbox id')
  return `/api/sandbox/${encodeURIComponent(sandboxId)}/${path}`
}

/** The sandboxes the signed-in user can work in (an admin: all; anyone else: those they're invited to): [{ id, name }]. */
export async function fetchSandboxes() {
  try {
    const res = await fetch('/api/sandbox', { credentials: 'same-origin', headers: onBehalfOfHeaders() })
    if (!res.ok) return []
    return (await res.json()).filter((s) => s.status !== 'CLOSED').map((s) => ({ id: s.id, name: s.name }))
  } catch {
    return []
  }
}
