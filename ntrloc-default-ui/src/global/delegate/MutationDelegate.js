/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { csrfToken } from '../csrf'
import { onBehalfOfHeaders } from '../viewmodel/actingFor'

async function post(path, request) {
  return fetch(path, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrfToken() ?? '', ...onBehalfOfHeaders() },
    body: JSON.stringify(request),
  })
}

/** What a mutation request still needs before it can be made: { ready, requirements, problems }. Writes nothing. */
export async function validateMutation(request) {
  const res = await post('/api/mutation/validate', request)
  if (!res.ok) throw new Error(`Couldn't check the request (${res.status})`)
  return res.json()
}

/** Makes a mutation request, all or nothing: { items, itemLinks, binaryLinks }, or the problems that stopped it. */
export async function submitMutation(request) {
  const res = await post('/api/mutation', request)
  const body = await res.json().catch(() => ({}))
  if (!res.ok) throw Object.assign(new Error(`The request was refused (${res.status})`), { problems: body.errors ?? [] })
  return body
}
