/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { onBehalfOfHeaders } from '../viewmodel/actingFor'

async function getJson(path, headers = {}) {
  try {
    const res = await fetch(path, { credentials: 'same-origin', headers: { Accept: 'application/json', ...headers } })
    return res.ok ? await res.json() : null
  } catch {
    return null
  }
}

/**
 * Who's signed in (AccountController): { displayName, email, isAdmin }; null if it can't be had. actedAs: who an admin
 * acting for someone is acting as, rather than the admin themselves.
 */
export const fetchMe = ({ actedAs = false } = {}) => getJson('/api/account/me', actedAs ? onBehalfOfHeaders() : {})

/** The users an admin may act as: those who aren't admins, by name ([{ id, displayName, email }]); empty if it can't be had. */
export async function fetchActableUsers() {
  const users = (await getJson('/api/admin/users')) ?? []
  return users.filter((u) => !u.isAdmin).sort((a, b) => a.displayName.localeCompare(b.displayName))
}
