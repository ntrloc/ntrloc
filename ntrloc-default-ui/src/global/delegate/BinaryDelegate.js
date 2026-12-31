/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { csrfToken } from '../csrf'
import { onBehalfOfHeaders } from '../viewmodel/actingFor'

/** Uploads a file, answering with its binary id; until an item holds it, only its uploader can see it. */
export async function uploadBinary(file) {
  const body = new FormData()
  body.append('file', file)
  const res = await fetch('/api/binary/upload', { method: 'POST', credentials: 'same-origin', headers: { 'X-XSRF-TOKEN': csrfToken() ?? '', ...onBehalfOfHeaders() }, body })
  if (!res.ok) throw new Error(`Couldn't upload ${file.name} (${res.status})`)
  return (await res.json()).id
}
