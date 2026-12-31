/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef, useState } from 'react'
import { recalculateCategories } from '../../global/delegate/ItemDelegate'
import { fetchItem } from '../../global/delegate/ProjectionDelegate'
import { useWorkspace } from '../../global/viewmodel/WorkspaceContext'
import { editTargetLabel, editTargets, editTree, laggingLines } from './conformanceModel'
import { binaryLinksShown, defaultDisplay, displayOptions } from './displayChoice'
import { rawValue, treeOf, valueAt, withValueAt } from './propertyTree'

const hidden = (choices) => Object.fromEntries(Object.entries(choices ?? {}).map(([name, chosen]) => [name, { ...chosen, shown: false }]))

/**
 * The display with no links nested: an expanded item's links are on the canvas instead, and so are its binaries, unless
 * it's being edited (attaching and detaching happen in its binary sections).
 */
function withoutLinks(display, editing) {
  return { ...display, links: hidden(display.links), ...(editing ? {} : { binaryLinks: hidden(display.binaryLinks) }) }
}

/** What's displayed, but no properties: editing, they're fields instead. */
const withoutProperties = (display) => ({ ...display, properties: new Set() })

/** The item as it'll be once the pending change is saved: its own values, with those changed (by path) in their place. */
function withPending(item, pending) {
  if (!pending) return item
  return { ...item, properties: Object.entries(pending.values).reduce((values, [path, v]) => withValueAt(values, path, v), item.properties) }
}

/**
 * One item node: its type, the item (as it came, then loaded in full, again with each new node.version; `loaded` once
 * it is), what it displays (a display carried over from a search gains the binary links a search doesn't show), and what
 * it shows given that, its pending values (`pending`) and whether it's expanded or being edited. Edited, its fields are
 * its own edit's (item.edit: each property as its revision defines it, and whether the user may change it), or, for an
 * item behind its type, a newer revision's (`target`). What's said of it lagging, and an admin's recalculation of its
 * categories. deletes: the items the pending change deletes.
 */
export function useItemNodeViewModel(node, schema, pending, deletes) {
  const type = schema?.items.find((t) => t.name === node.item.itemType)
  const options = displayOptions(schema, type, { withBinaries: true })
  const [display, setDisplay] = useState(() =>
    node.display ? { states: true, categories: true, ...node.display, binaryLinks: { ...binaryLinksShown(options), ...node.display.binaryLinks } } : defaultDisplay(options),
  )
  const [item, setItem] = useState(node.item)
  const [loaded, setLoaded] = useState(!node.load)
  // Whether a load is under way (the first, or again after a save).
  const [loading, setLoading] = useState(node.load === true)
  const [error, setError] = useState(null)
  const [target, setTarget] = useState(null)
  // Loaded again after a recalculation changes its categories, as after a save (node.version).
  const [refresh, setRefresh] = useState(0)
  const [recalculation, setRecalculation] = useState({ busy: false, note: null })
  const editing = node.editing === true
  const { sandboxId, key } = useWorkspace()
  // The workspace it came from; in another (or as someone else), it loads again (and may not be there at all: `missing`).
  const cameFrom = useRef(key)
  const [missing, setMissing] = useState(false)

  useEffect(() => {
    if (!node.load && cameFrom.current === key) return
    setLoading(true)
    fetchItem(node.item.itemType, node.item.itemId, sandboxId).then(
      (full) => {
        setMissing(!full)
        if (full) {
          setItem(full)
          setLoaded(true)
        }
        setLoading(false)
      },
      (e) => {
        setError(e.message)
        setLoading(false)
      },
    )
  }, [node.load, node.version, refresh, sandboxId, key, node.item.itemType, node.item.itemId])

  async function recalculate() {
    setRecalculation({ busy: true, note: null })
    try {
      const { added, removed } = await recalculateCategories(node.item.itemId)
      const changes = [added.length && `added ${added.join(', ')}`, removed.length && `removed ${removed.join(', ')}`].filter(Boolean)
      setRecalculation({ busy: false, note: changes.length ? `Recalculated: ${changes.join('; ')}.` : 'Recalculated: no change.' })
      if (changes.length) setRefresh((n) => n + 1)
    } catch (e) {
      setRecalculation({ busy: false, note: e.message })
    }
  }

  const targets = loaded ? editTargets(item.edit) : []
  const tree = loaded && item.edit ? editTree(item.edit, target) : treeOf(type)

  /** A link of this item's, as the pending change keeps it. */
  const linkOf = (link, name) => ({ linkId: link.linkId, ownerType: node.item.itemType, name, ends: [node.item.itemId, link.item.itemId] })

  /** A binary this item holds through a binary link, as the pending change keeps it. */
  const heldOf = (name, held) => ({ linkId: held.link.linkId, itemId: node.item.itemId, itemType: node.item.itemType, name })

  /** A property's own value (at a path), as a field holds it: without a controlled list's labels. */
  const ownValue = (path) => rawValue(valueAt(item?.properties, path))

  const shownDisplay = (editing ? withoutProperties : (d) => d)(node.expanded ? withoutLinks(display, editing) : display)

  return {
    type,
    options,
    display,
    setDisplay,
    item,
    loaded,
    loading,
    missing,
    error,
    editing,
    deleted: deletes[node.item.itemId] === true,
    expandable:
      item &&
      (Object.entries(item.links ?? {}).some(([name, list]) => display.links[name]?.shown && list.length > 0) ||
        Object.entries(item.binaries ?? {}).some(([name, list]) => display.binaryLinks?.[name]?.shown && list.length > 0)),
    shownItem: item && withPending(item, pending),
    shownDisplay,
    linkOf,
    heldOf,
    tree,
    targets: targets.map((revision) => ({ revision, label: editTargetLabel(revision, item.edit.revision, targets[targets.length - 1]) })),
    target: target ?? item?.edit?.revision,
    chooseTarget: (revision) => setTarget(revision === item.edit.revision ? null : revision),
    lagging: laggingLines(item?.conformance, item?.edit?.toMeet),
    recalculation,
    recalculate,
    ownValue,
    fieldValue: (path) => (pending && path in pending.values ? pending.values[path] : ownValue(path)),
    linkedIds: (name) => new Set((item?.links?.[name] ?? []).map((l) => l.item.itemId)),
  }
}
