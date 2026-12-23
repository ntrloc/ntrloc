/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useSyncExternalStore } from 'react'
import { onOperationalProblemsChanged } from '../delegate/ClusterEventDelegate'
import { actOnProblem, fetchProblems } from '../delegate/ProblemsDelegate'

// The server's current problems (docs/ntrloc-operational-problems-design.md §2), shared by everything that shows them:
// the Operations screen's Problems card and the sidebar's count. Fetched once, kept, and fetched again whenever the
// server says problems may have changed, so every consumer updates together.
let problems = []
let status = 'loading' // 'loading' | 'ready' | 'error'
let started = false
let latest = 0
const listeners = new Set()

function notify() {
  listeners.forEach((listener) => listener())
}

function subscribe(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

function load() {
  const mine = ++latest
  return fetchProblems()
    .then((loaded) => {
      if (mine !== latest) return
      problems = loaded
      status = 'ready'
      notify()
    })
    .catch(() => {
      if (mine !== latest) return
      // Keep showing what was there; only a first load that fails shows as an error.
      if (status === 'loading') status = 'error'
      notify()
    })
}

function start() {
  if (started) return
  started = true
  void load()
  onOperationalProblemsChanged(() => load())
}

// { status, problems }: problems as the server sends them, newest first. Only admins see problems: with enabled
// false (not an admin, or not known yet) nothing is fetched.
export function useProblems({ enabled = true } = {}) {
  useEffect(() => {
    if (enabled) start()
  }, [enabled])
  const currentStatus = useSyncExternalStore(subscribe, () => status)
  const currentProblems = useSyncExternalStore(subscribe, () => problems)
  return { status: currentStatus, problems: currentProblems }
}

// Does an action, then reads the problems again (the change event follows too, but the admin shouldn't wait for it),
// whether it was done or refused: a refusal means the list was out of date.
export async function act(problem, action) {
  try {
    await actOnProblem(problem.key, action.id)
  } finally {
    await load()
  }
}

// Problems by area, in order of each area's newest problem: [{ area, label, problems }].
export function byArea(list) {
  const groups = new Map()
  for (const problem of list) {
    if (!groups.has(problem.area)) groups.set(problem.area, { area: problem.area, label: problem.areaLabel, problems: [] })
    groups.get(problem.area).problems.push(problem)
  }
  return [...groups.values()]
}
