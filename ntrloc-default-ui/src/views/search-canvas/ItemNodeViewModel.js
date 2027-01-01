/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef, useState } from 'react'
import { recalculateCategories } from '../../global/delegate/ItemDelegate'
import { fetchItem } from '../../global/delegate/ProjectionDelegate'
import { useSettings } from '../../global/viewmodel/SettingsContext'
import { useWorkspace } from '../../global/viewmodel/WorkspaceContext'
import { editTargetLabel, editTargets, editTree, laggingLines } from './conformanceModel'
import { displayOptions, startingDisplay } from './displayChoice'
import { rawValue, treeOf, valueAt, withValueAt } from './propertyTree'

/** The names of the links (or binary links) a display shows. */
const shownNames = (chosen) => new Set(Object.entries(chosen ?? {}).filter(([, c]) => c.shown).map(([name]) => name))

/** The items an item is linked to through a link. */
const linkedIdsOf = (item, name) => new Set((item?.links?.[name] ?? []).map((l) => l.item.itemId))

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
 * it shows given that, its pending values (`pending`) and whether it's being edited. Edited, its fields are
 * its own edit's (item.edit: each property as its revision defines it, and whether the user may change it), or, for an
 * item behind its type, a newer revision's (`target`). What's said of it lagging, and an admin's recalculation of its
 * categories. deletes: the items the pending change deletes.
 */
export function useItemNodeViewModel(node, schema, pending, deletes) {
  const type = schema?.items.find((t) => t.name === node.item.itemType)
  const options = displayOptions(schema, type, { withBinaries: true })
  const { settings } = useSettings()
  // Brought out of a search, it shows what the search did, and its binary links as the user's settings say.
  const [display, setDisplay] = useState(() => {
    const starting = startingDisplay(settings, type?.name, options)
    return node.display ? { states: true, categories: true, ...node.display, binaryLinks: { ...starting.binaryLinks, ...node.display.binaryLinks } } : starting
  })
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

  // What it's read, by kind ('link' or 'binary') and name: what its display showed to start with, and what's been
  // opened since; the rest is only counted (aggregates), each a folded section until opened.
  const read = useRef(null)
  if (read.current === null) read.current = { link: shownNames(display.links), binary: shownNames(display.binaryLinks) }

  /** Loads it again, with what's read so far and these (by kind); resolves to the item, or null. */
  function load({ link = [], binary = [] } = {}) {
    link.forEach((name) => read.current.link.add(name))
    binary.forEach((name) => read.current.binary.add(name))
    setLoading(true)
    const spec = { links: [...read.current.link], binaries: [...read.current.binary], counts: true }
    return fetchItem(node.item.itemType, node.item.itemId, sandboxId, spec).then(
      (full) => {
        setMissing(!full)
        if (full) {
          setItem(full)
          setLoaded(true)
        }
        setLoading(false)
        return full
      },
      (e) => {
        setError(e.message)
        setLoading(false)
        return null
      },
    )
  }

  useEffect(() => {
    if (!node.load && cameFrom.current === key) return
    void load()
    // load reads what's read as it stands; only these call for loading again.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [node.load, node.version, refresh, sandboxId, key, node.item.itemType, node.item.itemId])

  const counts = { link: item?.aggregates?.linkCounts ?? {}, binary: item?.aggregates?.binaryCounts ?? {} }
  /** Of these names (of a kind), those it has and hasn't read. */
  const unread = (kind, names) => [...names].filter((name) => counts[kind][name] > 0 && !read.current[kind].has(name))
  const displayKey = { link: 'links', binary: 'binaryLinks' }

  /** Shows these (by kind) in its display, reading those it hasn't. */
  function open(names) {
    setDisplay((d) => {
      const next = { ...d }
      for (const kind of ['link', 'binary']) {
        const field = displayKey[kind]
        next[field] = { ...d[field] }
        for (const name of names[kind] ?? []) next[field][name] = { ...d[field][name], shown: true }
      }
      return next
    })
    const link = unread('link', names.link ?? [])
    const binary = unread('binary', names.binary ?? [])
    if (link.length || binary.length) void load({ link, binary })
  }

  /** What the Display menu chose; a link or binary link newly shown is read if it wasn't. */
  function chooseDisplay(next) {
    setDisplay(next)
    const link = unread('link', shownNames(next.links))
    const binary = unread('binary', shownNames(next.binaryLinks))
    if (link.length || binary.length) void load({ link, binary })
  }

  // Editing, everything it has is open, to edit.
  useEffect(() => {
    if (!editing || !loaded) return
    open({ link: Object.keys(counts.link), binary: Object.keys(counts.binary) })
    // Only starting to edit, or loading, calls for this.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [editing, loaded])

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

  const shownDisplay = editing ? withoutProperties(display) : display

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
    shownItem: item && withPending(item, pending),
    shownDisplay,
    linkOf,
    heldOf,
    tree,
    targets: targets.map((revision) => ({ revision, label: editTargetLabel(revision, item.edit.revision, targets.at(-1)) })),
    target: target ?? item?.edit?.revision,
    chooseTarget: (revision) => setTarget(revision === item.edit.revision ? null : revision),
    lagging: laggingLines(item?.conformance, item?.edit?.toMeet),
    recalculation,
    recalculate,
    ownValue,
    fieldValue: (path) => (pending && path in pending.values ? pending.values[path] : ownValue(path)),
    linkedIds: (name) => linkedIdsOf(item, name),
    chooseDisplay,
    // Its sections: how many of each it has, whether each is open (read and shown), and opening one. Once loaded.
    sections: loaded
      ? {
          counts,
          isOpen: (kind, name) => read.current[kind].has(name) && Boolean(display[displayKey[kind]]?.[name]?.shown),
          open: (kind, name) => open({ [kind]: [name] }),
          loading,
          types: (kind, name) => (kind === 'link' ? (type?.links?.[name]?.targets ?? []) : [type?.binaryLinks?.[name]?.accepts].filter(Boolean)),
        }
      : null,
    /** Starts a link through name once what it's already linked to is known: loaded first, if it isn't. */
    startLink: (name, onStartLink) => {
      if (unread('link', [name]).length === 0) return onStartLink(name, linkedIdsOf(item, name))
      void load({ link: [name] }).then((full) => full && onStartLink(name, linkedIdsOf(full, name)))
    },
  }
}
