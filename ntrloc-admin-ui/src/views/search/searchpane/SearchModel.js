/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { deleteItem as deleteItemDelegate, fetchCollectionProjection } from './SearchDelegate'
import { toSearchResultItemModel } from './SearchResultItemModel'

const DEFAULT_LIMIT = 50

/**
 * One pane's search, the only code using SearchDelegate. It knows offset, limit and totalCount, as the protocol does;
 * pages are SearchPaneViewModel's. Arrow-field methods, so they work detached.
 */
export class SearchModel {
  #status = 'idle' // 'idle' | 'loading' | 'ready' | 'error'
  #items = []
  #itemTypeName = null
  #propertyPaths = null
  #sortField = null
  #sortDirection = 'ASC'
  #filter = null
  #offset = 0
  #limit = DEFAULT_LIMIT
  #totalCount = 0
  #draftId
  #listeners = new Set()

  constructor(draftId = null) {
    this.#draftId = draftId
  }

  // Switching between live and a draft re-runs the last search, if there was one.
  setDraftId = (draftId) => {
    if (draftId === this.#draftId) return
    this.#draftId = draftId
    if (this.#itemTypeName !== null) void this.#fetch()
  }

  // Runs a search. propertyPaths: dot-paths, or null for all. The criteria are remembered so a page change re-runs
  // them; a null filter or sort means none.
  search = (itemTypeName, propertyPaths, { sortField = null, sortDirection = 'ASC', filter = null, limit = DEFAULT_LIMIT } = {}) => {
    this.#itemTypeName = itemTypeName
    this.#propertyPaths = propertyPaths
    this.#sortField = sortField
    this.#sortDirection = sortDirection
    this.#filter = filter
    this.#limit = limit
    this.#offset = 0
    return this.#fetch()
  }

  fetchOffset = (offset) => {
    this.#offset = Math.max(0, offset)
    return this.#fetch()
  }

  // Re-fetches the current page after a successful delete, rather than removing the item from
  // #items locally -- totalCount/pagination need to reflect the deletion too, not just the visible
  // row, and this is the one place that already knows how to re-run the last search.
  deleteItem = async (itemId) => {
    await deleteItemDelegate(itemId)
    return this.#fetch()
  }

  #fetch = async () => {
    this.#status = 'loading'
    this.#notify()
    try {
      const raw = await fetchCollectionProjection(this.#draftId, {
        itemTypeName: this.#itemTypeName,
        offset: this.#offset,
        limit: this.#limit,
        properties: this.#propertyPaths,
        sortField: this.#sortField,
        sortDirection: this.#sortDirection,
        filter: this.#filter,
        includePermissions: true,
        // A result dragged onto the inventory canvas brings its display binary with it, for the node's thumbnail.
        includeDisplayBinary: true,
      })
      this.#items = raw.items.map(toSearchResultItemModel)
      this.#totalCount = raw.totalCount
      this.#status = 'ready'
    } catch {
      this.#status = 'error'
    }
    this.#notify()
  }

  getStatus = () => this.#status

  getItems = () => this.#items

  getOffset = () => this.#offset

  getLimit = () => this.#limit

  getTotalCount = () => this.#totalCount

  subscribe = (listener) => {
    this.#listeners.add(listener)
    return () => this.#listeners.delete(listener)
  }

  #notify() {
    this.#listeners.forEach((listener) => listener())
  }
}
