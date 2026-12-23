/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useSyncExternalStore } from 'react'
import {
  fetchCategories,
  createCategory as createCategoryRequest,
  updateCategory as updateCategoryRequest,
  deleteCategory as deleteCategoryRequest,
} from '../delegate/CategoryDelegate'
import { onAccessChanged, onChangesetChanged } from '../delegate/ClusterEventDelegate'
import { useWorkspace } from '../viewmodel/useWorkspace'

// The categories as live has them, or as a changeset has them -- whichever the tab works in (useWorkspace) -- cached
// per source and shared by every consumer. Categories change only in a changeset (docs/ntrloc-changesets-plan.md Phase
// 3); a source is read again when it changes: live on accessChanged (a changeset applied), a changeset on
// changesetChanged (anyone's edit to it). A write also updates its own source from the response at once.

const LIVE = 'live'
// key -> { status: 'loading' | 'ready' | 'error', categories }
let cache = import.meta.hot?.data?.categoryCache ?? new Map()
const listeners = new Set()

function notify() {
  listeners.forEach((listener) => listener())
}

function subscribe(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

const keyOf = (changesetId) => changesetId ?? LIVE
const changesetOf = (key) => (key === LIVE ? null : key)

function load(key) {
  const current = cache.get(key)
  if (!current) {
    cache = new Map(cache).set(key, { status: 'loading', categories: null })
    notify()
  }
  return fetchCategories(changesetOf(key))
    .then((categories) => {
      cache = new Map(cache).set(key, { status: 'ready', categories })
      notify()
    })
    .catch((error) => {
      if (current?.status === 'ready') {
        console.error('Failed to reload categories', error)
      } else {
        cache = new Map(cache).set(key, { status: 'error', categories: null })
        notify()
      }
    })
}

function reloadIfLoaded(key) {
  if (cache.has(key)) void load(key)
}

onAccessChanged(() => reloadIfLoaded(LIVE))
onChangesetChanged((change) => {
  if (change === null) [...cache.keys()].forEach(reloadIfLoaded)
  else reloadIfLoaded(change.changesetId)
})

if (import.meta.hot) {
  import.meta.hot.dispose((data) => {
    data.categoryCache = cache
  })
}

function put(key, update) {
  const entry = cache.get(key)
  if (!entry?.categories) return
  cache = new Map(cache).set(key, { ...entry, categories: update(entry.categories) })
  notify()
}

function useEntry() {
  const { changeset } = useWorkspace()
  const key = keyOf(changeset?.id)
  const entry = useSyncExternalStore(subscribe, () => cache.get(key))
  useEffect(() => {
    if (!cache.has(key)) void load(key)
  }, [key])
  return { key, entry: entry ?? { status: 'loading', categories: null } }
}

export function useCategoryStatus() {
  return useEntry().entry.status
}

// Reads, and -- in a changeset only -- changes. A change names the version the category was read at; refused (409)
// if it has changed in the changeset since.
export function useCategoryModel() {
  const { key, entry } = useEntry()
  const categories = entry.categories ?? []
  const changesetId = changesetOf(key)

  function getCategoriesForItemType(itemTypeId) {
    return categories.filter((m) => m.scopeKind === 'ITEM_TYPE' && m.scopeId === itemTypeId)
  }

  function getAllCategories() {
    return categories
  }

  async function createCategory({ name, description, scopeKind, scopeId }) {
    const category = await createCategoryRequest(changesetId, { name, description, scopeKind, scopeId })
    put(key, (list) => (list.some((c) => c.id === category.id) ? list : [...list, category]))
    return category
  }

  async function updateCategory(id, { name, description }) {
    const version = categories.find((c) => c.id === id)?.version
    const category = await updateCategoryRequest(changesetId, id, { name, description, version })
    put(key, (list) => list.map((c) => (c.id === id ? category : c)))
    return category
  }

  async function deleteCategory(id) {
    const version = categories.find((c) => c.id === id)?.version
    await deleteCategoryRequest(changesetId, id, version)
    put(key, (list) => list.filter((c) => c.id !== id))
  }

  return { getCategoriesForItemType, getAllCategories, createCategory, updateCategory, deleteCategory, inChangeset: changesetId !== null }
}
