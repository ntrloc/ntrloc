/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useSyncExternalStore } from 'react'
import { fetchPipelineForItemType, savePipeline as savePipelineRequest } from '../delegate/PipelineDelegate'
import { onAccessChanged, onChangesetChanged } from '../delegate/ClusterEventDelegate'
import { useWorkspace } from '../viewmodel/useWorkspace'

// An item type's pipeline as live has it, or as the changeset the tab works in has it (useWorkspace), fetched on
// demand and cached per source and type: { status: 'loading' | 'ready' | 'error', pipeline }. Pipelines change only in
// a changeset (docs/ntrloc-changesets-plan.md Phase 3); live's are read again on accessChanged (a changeset applied), a
// changeset's on changesetChanged.

const LIVE = 'live'
let cache = import.meta.hot?.data?.pipelineCache ?? new Map()
const listeners = new Set()

function notify() {
  listeners.forEach((listener) => listener())
}

function subscribe(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

const keyOf = (changesetId, itemTypeId) => `${changesetId ?? LIVE}:${itemTypeId}`

function load(changesetId, itemTypeId) {
  const key = keyOf(changesetId, itemTypeId)
  const current = cache.get(key)
  if (!current) {
    cache = new Map(cache).set(key, { status: 'loading', pipeline: null })
    notify()
  }
  fetchPipelineForItemType(changesetId, itemTypeId)
    .then((pipeline) => {
      cache = new Map(cache).set(key, { status: 'ready', pipeline })
      notify()
    })
    .catch((error) => {
      console.error('Failed to load pipeline for item type', itemTypeId, error)
      if (current?.status !== 'ready') {
        cache = new Map(cache).set(key, { status: 'error', pipeline: null })
        notify()
      }
    })
}

// Reloads the loaded entries of one source (a changeset's id, or LIVE), or of every source with null.
function reloadSource(source) {
  for (const key of cache.keys()) {
    const [keySource, itemTypeId] = key.split(':')
    if (source === null || keySource === source) load(keySource === LIVE ? null : keySource, itemTypeId)
  }
}

onAccessChanged(() => reloadSource(LIVE))
onChangesetChanged((change) => reloadSource(change === null ? null : change.changesetId))

if (import.meta.hot) {
  import.meta.hot.dispose((data) => {
    data.pipelineCache = cache
  })
}

export function usePipelineForItemType(itemTypeId) {
  const { changeset } = useWorkspace()
  const changesetId = changeset?.id ?? null
  const key = keyOf(changesetId, itemTypeId)
  const entry = useSyncExternalStore(subscribe, () => cache.get(key))
  useEffect(() => {
    if (!cache.has(key)) load(changesetId, itemTypeId)
  }, [key, changesetId, itemTypeId])

  // The editor's save, in the changeset: the pipeline as edited and its layout, with the version it was read at.
  // Updates the cache from the response.
  async function savePipeline({ pipeline, layout }) {
    const current = cache.get(key)?.pipeline
    const saved = await savePipelineRequest(changesetId, itemTypeId, { pipeline, layout, version: current.version })
    cache = new Map(cache).set(key, { status: 'ready', pipeline: saved })
    notify()
    return saved
  }

  return { ...(entry ?? { status: 'loading', pipeline: null }), savePipeline, inChangeset: changesetId !== null }
}
