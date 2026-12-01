import { useEffect, useSyncExternalStore } from 'react'
import {
  fetchCategories,
  createCategory as createCategoryRequest,
  updateCategory as updateCategoryRequest,
  deleteCategory as deleteCategoryRequest,
} from '../delegate/CategoryDelegate'

// Same cache-plus-useSyncExternalStore shape as SchemaCache, scoped to categories instead -- fetched
// once, shared by every consumer. No cluster event to listen for here (see ClusterEventDelegate's
// own hardcoded EVENT_TYPES list): nothing outside this app's own create/update/delete calls below
// ever changes a category, so there's nothing to push-reload for, unlike the schema.
//
// create/update/delete mutate cachedCategories directly from the response, same as the old vanilla-JS
// admin UI's category-service.js did -- no need to refetch the whole list after a write.

let cachedCategories = import.meta.hot?.data?.cachedCategories ?? null
let status = import.meta.hot?.data?.status ?? 'loading' // 'loading' | 'ready' | 'error'
let hasStartedLoading = import.meta.hot?.data?.hasStartedLoading ?? false
const listeners = new Set()

function notify() {
  listeners.forEach((listener) => listener())
}

function subscribe(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

function getSnapshot() {
  return cachedCategories
}

function getStatusSnapshot() {
  return status
}

function load() {
  hasStartedLoading = true
  const isInitialLoad = cachedCategories === null
  if (isInitialLoad) {
    status = 'loading'
    notify()
  }
  return fetchCategories()
    .then((categories) => {
      cachedCategories = categories
      status = 'ready'
      notify()
    })
    .catch((error) => {
      if (isInitialLoad) {
        status = 'error'
        notify()
      } else {
        console.error('Failed to reload categories', error)
      }
    })
}

function ensureLoadStarted() {
  if (!hasStartedLoading) void load()
}

// Same Vite-HMR hand-off as SchemaCache's own dispose handler -- see that file's comment.
if (import.meta.hot) {
  import.meta.hot.dispose((data) => {
    data.cachedCategories = cachedCategories
    data.status = status
    data.hasStartedLoading = hasStartedLoading
  })
}

export function useCategoryStatus() {
  const currentStatus = useSyncExternalStore(subscribe, getStatusSnapshot)
  useEffect(() => {
    ensureLoadStarted()
  }, [])
  return currentStatus
}

async function createCategory({ name, description, scopeKind, scopeId }) {
  const category = await createCategoryRequest({ name, description, scopeKind, scopeId })
  cachedCategories = [...(cachedCategories ?? []), category]
  notify()
  return category
}

async function updateCategory(id, { name, description }) {
  const category = await updateCategoryRequest(id, { name, description })
  cachedCategories = (cachedCategories ?? []).map((m) => (m.id === id ? category : m))
  notify()
  return category
}

async function deleteCategory(id) {
  await deleteCategoryRequest(id)
  cachedCategories = (cachedCategories ?? []).filter((m) => m.id !== id)
  notify()
}

export function useCategoryModel() {
  const categories = useSyncExternalStore(subscribe, getSnapshot)
  useEffect(() => {
    ensureLoadStarted()
  }, [])

  function getCategoriesForItemType(itemTypeId) {
    return (categories ?? []).filter((m) => m.scopeKind === 'ITEM_TYPE' && m.scopeId === itemTypeId)
  }

  function getAllCategories() {
    return categories ?? []
  }

  return { getCategoriesForItemType, getAllCategories, createCategory, updateCategory, deleteCategory }
}
