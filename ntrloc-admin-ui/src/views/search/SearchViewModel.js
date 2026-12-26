/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useRef, useState } from 'react'

/** The open panes, search or item, each with a stable id, and which one (if any) is maximized. */
export function useSearchViewModel() {
  const [panes, setPanes] = useState([])
  const [maximizedPaneId, setMaximizedPaneId] = useState(null)
  const nextPaneId = useRef(1)

  function addSearchPane() {
    const id = nextPaneId.current++
    setPanes((current) => [...current, { id, kind: 'search' }])
  }

  // itemTypeName/itemId identify what to show -- ItemPaneView fetches the rest itself (see
  // ItemPaneModel). Always opens a new pane, even for an item already open elsewhere; no dedup.
  function addItemPane(itemTypeName, itemId) {
    const id = nextPaneId.current++
    setPanes((current) => [...current, { id, kind: 'item', itemTypeName, itemId }])
  }

  function removePane(id) {
    setPanes((current) => current.filter((pane) => pane.id !== id))
    // A closed pane can't stay "the maximized one" -- otherwise every other pane would remain
    // hidden behind a maximize that no longer has anything to restore.
    setMaximizedPaneId((current) => (current === id ? null : current))
  }

  // Toggling the already-maximized pane restores it; toggling any other pane maximizes that one
  // instead (and implicitly un-maximizes whatever was maximized before, since only one id is ever
  // tracked) -- this is the whole of "maximize" behavior, no stack or z-order history needed.
  function toggleMaximize(id) {
    setMaximizedPaneId((current) => (current === id ? null : id))
  }

  // Closes every item pane showing an item that's been deleted (there may be several).
  function closeItemPanesFor(itemId) {
    const closedIds = new Set(panes.filter((pane) => pane.kind === 'item' && pane.itemId === itemId).map((pane) => pane.id))
    setPanes((current) => current.filter((pane) => !(pane.kind === 'item' && pane.itemId === itemId)))
    if (closedIds.size > 0) {
      setMaximizedPaneId((current) => (closedIds.has(current) ? null : current))
    }
  }

  return { panes, addSearchPane, addItemPane, removePane, closeItemPanesFor, maximizedPaneId, toggleMaximize }
}
