/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useSyncExternalStore } from 'react'

/**
 * Who the admin is acting for: a user ({ id, displayName, email }), or null when acting as themselves. What a user sees
 * and does -- their schema, projections and mutations -- is fetched on their behalf (onBehalfOfHeaders); the admin's
 * own screens never are. Kept for the browser tab, like a draft.
 */
const STORAGE_KEY = 'ntrloc-acting-for'

function stored() {
  try {
    return JSON.parse(sessionStorage.getItem(STORAGE_KEY)) ?? null
  } catch {
    return null
  }
}

let actingFor = stored()
const listeners = new Set()

export function getActingFor() {
  return actingFor
}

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

/**
 * Views holding what the current user saw (e.g. Inventory's canvas) can be asked before switching: a guard returning
 * false keeps things as they are. Returns the function that removes it.
 */
const guards = new Set()

export function guardActingForChange(guard) {
  guards.add(guard)
  return () => guards.delete(guard)
}

/** Switches who's acted for (null: yourself again), unless a guard refuses. Returns whether it did. */
export function changeActingFor(user) {
  if ((actingFor?.id ?? null) === (user?.id ?? null)) return true
  for (const guard of guards) if (guard() === false) return false
  setActingFor(user)
  return true
}

export function onActingForChanged(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function useActingFor() {
  return useSyncExternalStore(onActingForChanged, getActingFor)
}

/** The headers that make a request run as the user acted for, if any. */
export function onBehalfOfHeaders() {
  return actingFor ? { 'On-Behalf-Of': actingFor.id } : {}
}
