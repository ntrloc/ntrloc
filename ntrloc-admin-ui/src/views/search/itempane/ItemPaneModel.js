/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { fetchItemProjection } from '../searchpane/SearchDelegate'

// Owns this pane's single-item fetch -- one instance per pane (see ItemPaneViewModel), not a
// shared/global singleton. Unlike SearchModel, there's no property/link restriction: an ItemPane
// exists to show the *entire* item, so properties/links are left null (every property, every direct
// link -- see ItemProjectionSpec's own contract), and states are requested too. What may be edited comes with every
// single-item read (its edit), so permissions aren't asked for.
// The raw ProjectedItem is stored as-is rather than narrowed into its own view-model shape -- unlike
// SearchResultItemModel, nothing here is deliberately dropped.
export class ItemPaneModel {
  #status = 'idle' // 'idle' | 'loading' | 'ready' | 'notFound' | 'error'
  #item = null
  #listeners = new Set()

  load = async (itemTypeName, itemId, draftId) => {
    this.#status = 'loading'
    this.#notify()
    try {
      const item = await fetchItemProjection(draftId, {
        itemTypeName,
        itemId,
        includeStates: true,
        // The inventory inspector refreshes its node's thumbnail from this.
        includeDisplayBinary: true,
      })
      if (item === null) {
        this.#status = 'notFound'
      } else {
        this.#item = item
        this.#status = 'ready'
      }
    } catch {
      this.#status = 'error'
    }
    this.#notify()
  }

  getStatus = () => this.#status

  getItem = () => this.#item

  subscribe = (listener) => {
    this.#listeners.add(listener)
    return () => this.#listeners.delete(listener)
  }

  #notify() {
    this.#listeners.forEach((listener) => listener())
  }
}
