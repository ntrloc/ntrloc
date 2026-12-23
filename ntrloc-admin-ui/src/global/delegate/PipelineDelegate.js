/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Owns every call to the category decision pipeline API: an item type's pipeline (every type has one), read in live
// (/api/admin/category-decision-pipelines) or as a changeset has it (/api/changesets/{id}/pipelines), and saved whole
// only in a changeset (docs/ntrloc-changesets-plan.md Phase 3), sending back the version it was read at.
import { changesetAddress, idSegment } from './draftAddress'

async function readErrorMessage(res, fallback) {
  const body = await res.json().catch(() => null)
  return body?.message || fallback
}

const pipelineAddress = (changesetId, itemTypeId) =>
  changesetId
    ? changesetAddress(changesetId, 'pipelines', 'by-item-type', idSegment(itemTypeId))
    : `/api/admin/category-decision-pipelines/by-item-type/${idSegment(itemTypeId)}`

// { id, itemTypeId, pipeline, layout, version? }, or null when the type has none.
export async function fetchPipelineForItemType(changesetId, itemTypeId) {
  const res = await fetch(pipelineAddress(changesetId, itemTypeId), { credentials: 'same-origin' })
  if (res.status === 404) return null
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to fetch pipeline (${res.status})`))
  return res.json()
}

// Saves the pipeline whole in the changeset; refused (409) if it has changed there since `version`.
export async function savePipeline(changesetId, itemTypeId, { pipeline, layout, version }) {
  const res = await fetch(pipelineAddress(changesetId, itemTypeId), {
    method: 'PUT',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ pipeline, layout, version }),
  })
  if (!res.ok) throw new Error(await readErrorMessage(res, `Failed to save pipeline (${res.status})`))
  return res.json()
}
