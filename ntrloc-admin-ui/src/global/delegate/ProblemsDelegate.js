/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Every call about the server's problems (/api/admin/operations/problems), admins only.

async function readErrorMessage(res, fallback) {
  const body = await res.json().catch(() => null)
  return body?.message || body?.reason || fallback
}

/**
 * [{ key, area, areaLabel, kind, severity (ALERT or NOTICE), since, actions: [{ id, label, explanation }], view: {
 * summary, detail, link }, fields }], newest first.
 */
export async function fetchProblems() {
  const res = await fetch('/api/admin/operations/problems', { credentials: 'same-origin' })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to load the problems (${res.status})`))
  return res.json()
}

/** Does one of a problem's actions. Refused (409) if the problem has since been resolved or changed. */
export async function actOnProblem(key, actionId) {
  const res = await fetch(`/api/admin/operations/problems/${encodeURIComponent(key)}/actions/${encodeURIComponent(actionId)}`, {
    method: 'POST',
    credentials: 'same-origin',
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `That couldn't be done (${res.status})`))
}
