/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { fetchItemProjection } from '../searchpane/SearchDelegate'

/**
 * One pane's item, fetched whole (every property and link, states too), kept as projected. What may be edited comes
 * with the read.
 */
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
