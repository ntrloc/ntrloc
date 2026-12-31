/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBehalfOfHeaders } from '../viewmodel/actingFor'
import { workspaceAddress } from './WorkspaceDelegate'

/** The schema the signed-in user may search, in live or a sandbox: item types, their properties and links (UserSchemaService). */
export async function fetchProjectionSchema(sandboxId = null) {
  const res = await fetch(workspaceAddress(sandboxId, 'schema/projection'), { credentials: 'same-origin', headers: onBehalfOfHeaders() })
  if (!res.ok) throw new Error(`Failed to load the schema (${res.status})`)
  return res.json()
}

/** What the signed-in user may fill in when creating each item type: properties, links and binary links. */
export async function fetchCreateSchema() {
  const res = await fetch('/api/schema/create', { credentials: 'same-origin', headers: onBehalfOfHeaders() })
  if (!res.ok) throw new Error(`Failed to load the schema (${res.status})`)
  return res.json()
}
