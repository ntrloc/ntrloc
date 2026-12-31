/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useSyncExternalStore } from 'react'

const STORAGE_KEY = 'ntrloc-acting-for'

function stored() {
  try {
    return JSON.parse(sessionStorage.getItem(STORAGE_KEY)) ?? null
  } catch {
    return null
  }
}

/**
 * Who an admin is acting as in this tab ({ id, displayName, email }), or null: every request then says so
 * (On-Behalf-Of), and the server answers, and records changes, as that user. Kept for the tab, across reloads.
 */
let actingFor = stored()
const listeners = new Set()

export const getActingFor = () => actingFor

export function setActingFor(user) {
  actingFor = user ? { id: user.id, displayName: user.displayName, email: user.email } : null
  try {
    if (actingFor) sessionStorage.setItem(STORAGE_KEY, JSON.stringify(actingFor))
    else sessionStorage.removeItem(STORAGE_KEY)
  } catch {
    // Storage blocked: acting for someone just won't outlast the page.
  }
  listeners.forEach((listener) => listener())
}

function subscribe(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export const useActingFor = () => useSyncExternalStore(subscribe, getActingFor)

/** The header a request carries while acting for someone. */
export const onBehalfOfHeaders = () => (actingFor ? { 'On-Behalf-Of': actingFor.id } : {})
