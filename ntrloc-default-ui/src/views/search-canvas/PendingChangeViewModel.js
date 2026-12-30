/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useMemo, useState } from 'react'
import { uploadBinary } from '../../global/delegate/BinaryDelegate'
import { submitMutation, validateMutation } from '../../global/delegate/MutationDelegate'
import { alreadyLinked, changedProperties, changeRequest, filesToAttach, isA, linkPropertiesOf, typeNameOf, typeOf } from './changeRequest'
import { layOut, linkBoxRoom } from './linkLayout'

/** How long the change has to stay unchanged before it's checked again. */
const CHECK_DELAY_MS = 300

let nextLinkId = 1

/** Whether a node can be one end of a new link: a draft with its type chosen, or an existing item. */
const linkable = (node) => (node.kind === 'draft' && node.typeName) || node.kind === 'item'

/** Whether an edited value is the item's own again: blank and absent count as the same. */
const sameValue = (a, b) => String(a ?? '') === String(b ?? '')

/** The link changes with this one's entry replaced, or dropped when it no longer changes anything. */
function withLinkChange(all, linkId, entry) {
  const { [linkId]: _, ...others } = all
  return entry.removed || Object.keys(entry.values).length ? { ...others, [linkId]: entry } : others
}

/**
 * The canvas's pending change: everything edited, made or linked since the last save, saved together as one mutation or
 * discarded together. It's implicit: nothing has to be opened or named to start one, and it's there only while there's
 * something in it. Drafts (new items) are canvas nodes; the rest is held here: `edits`, itemId to the changed values
 * of an existing item; `links`, the new links between nodes; `linkChanges`, linkId to an existing link's changed values
 * or its removal; `deletes`, itemId to true for each existing item to delete. Saved, lines (setLines) lose the links
 * removed and take the values changed, and deleted items leave the canvas. Checked against the server as it changes; `reasons` and
 * `problems` say what it still needs. Drafts' files are checked as files (by name), counting toward their binary
 * links' limits; they're uploaded only when the change is saved.
 */
export function usePendingChangeViewModel(schema, nodes, setNodes, sizes, setLines) {
  const [links, setLinks] = useState([])
  const [edits, setEdits] = useState({})
  const [linkChanges, setLinkChanges] = useState({})
  const [deletes, setDeletes] = useState({})
  const [linking, setLinking] = useState(null)
  const [validation, setValidation] = useState(null)
  const [saveProblems, setSaveProblems] = useState([])
  const [busy, setBusy] = useState(false)

  const request = useMemo(() => (schema ? changeRequest(schema, nodes, links, edits, linkChanges, deletes) : null), [schema, nodes, links, edits, linkChanges, deletes])
  const requestKey = JSON.stringify(request)
  const files = filesToAttach(nodes)
  const count = request ? request.items.length + request.itemLinks.length + request.binaryLinks.length : 0
  const drafts = nodes.filter((n) => n.kind === 'draft')

  useEffect(() => {
    if (!request || count === 0) {
      setValidation(null)
      return
    }
    let current = true
    const timer = setTimeout(() => {
      validateMutation(request).then(
        (result) => current && setValidation(result),
        (e) => current && setValidation({ ready: false, problems: [{ path: '', message: e.message }] }),
      )
    }, CHECK_DELAY_MS)
    return () => {
      current = false
      clearTimeout(timer)
    }
    // The request matters only through what it says, which requestKey stands for: moving a node doesn't change it.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [requestKey])

  useEffect(() => {
    if (!linking) return
    const cancel = (e) => e.key === 'Escape' && setLinking(null)
    document.addEventListener('keydown', cancel)
    return () => document.removeEventListener('keydown', cancel)
  }, [linking])

  /** An existing item's property, changed; changed back to its own value, it's no longer part of the change. */
  function edit(item, name, value, original) {
    setEdits((all) => {
      const entry = all[item.itemId] ?? { itemType: item.itemType, values: {} }
      const values = { ...entry.values }
      if (sameValue(value, original)) delete values[name]
      else values[name] = value
      const { [item.itemId]: _, ...others } = all
      return Object.keys(values).length ? { ...others, [item.itemId]: { ...entry, values } } : others
    })
  }

  /** Starts a link from a node; linkedIds: the items it's already linked to through this link, which can't be lit. */
  /**
   * An existing link's property, changed; changed back, it's no longer part of the change. link: { linkId, ownerType,
   * name, ends }, the link as seen from one of its items (of type ownerType, through `name`), and its two items' ids.
   */
  function editLink(link, property, value, original) {
    setLinkChanges((all) => {
      const entry = all[link.linkId] ?? { ...link, values: {}, removed: false }
      const values = { ...entry.values }
      if (sameValue(value, original)) delete values[property]
      else values[property] = value
      return withLinkChange(all, link.linkId, { ...entry, values })
    })
  }

  /** An existing link, to be removed; it stays shown, marked, until the change is saved or the removal undone. */
  function removeExistingLink(link) {
    setLinkChanges((all) => ({ ...all, [link.linkId]: { ...(all[link.linkId] ?? link), values: {}, removed: true } }))
  }

  const restoreLink = (linkId) => setLinkChanges((all) => withLinkChange(all, linkId, { ...all[linkId], removed: false }))

  /** An existing item, to be deleted when the change is saved; it stays shown, marked, until then or until it's kept. */
  function deleteItem(item) {
    setDeletes((all) => ({ ...all, [item.itemId]: true }))
    setNodes((current) => current.map((n) => (n.kind === 'item' && n.item.itemId === item.itemId ? { ...n, editing: false } : n)))
  }

  const keepItem = (itemId) =>
    setDeletes((all) => {
      const { [itemId]: _, ...others } = all
      return others
    })

  function startLink(node, name, linkedIds = new Set()) {
    const targets = typeOf(schema, node).links[name].targets
    const eligible = nodes.filter(
      (n) => n.id !== node.id && linkable(n) && isA(schema, typeNameOf(n), targets) && !(n.kind === 'item' && (linkedIds.has(n.item.itemId) || deletes[n.item.itemId])),
    )
    setLinking({ from: node.id, name, targets: new Set(eligible.filter((n) => !alreadyLinked(schema, links, node, name, n)).map((n) => n.id)) })
  }

  /**
   * Finishes the link being made on the node pressed, if it's one that could be the far end; otherwise just stops. Then
   * the nodes move apart as far as it takes for every pending link's box to fit between its ends.
   */
  function finishLink(targetId) {
    if (!linking) return
    const made = linking.targets.has(targetId)
    if (made) {
      const all = [...links, { id: `l${nextLinkId++}`, from: linking.from, name: linking.name, to: targetId, values: {} }]
      setLinks(all)
      const byId = new Map(nodes.map((n) => [n.id, n]))
      const positions = Object.fromEntries(nodes.filter(linkable).map((n) => [n.id, { x: n.x, y: n.y }]))
      layOut(positions, sizes, all, (l) => linkBoxRoom(linkPropertiesOf(schema, byId.get(l.from), l.name).length))
      setNodes((current) => current.map((n) => (positions[n.id] && (positions[n.id].x !== n.x || positions[n.id].y !== n.y) ? { ...n, ...positions[n.id], stack: undefined } : n)))
    }
    setLinking(null)
  }

  const setLinkValue = (id, name, value) => setLinks((all) => all.map((l) => (l.id === id ? { ...l, values: { ...l.values, [name]: value } } : l)))
  const removeLink = (id) => setLinks((all) => all.filter((l) => l.id !== id))

  /** Nodes gone from the canvas take their pending links with them, and the edits of items no longer shown anywhere. */
  function forget(removedIds, remaining) {
    setLinks((all) => all.filter((l) => !removedIds.has(l.from) && !removedIds.has(l.to)))
    const shown = new Set(remaining.filter((n) => n.kind === 'item').map((n) => n.item.itemId))
    setEdits((all) => Object.fromEntries(Object.entries(all).filter(([itemId]) => shown.has(itemId))))
    setLinkChanges((all) => Object.fromEntries(Object.entries(all).filter(([, c]) => c.ends.some((id) => shown.has(id)))))
    setDeletes((all) => Object.fromEntries(Object.entries(all).filter(([itemId]) => shown.has(itemId))))
    if (linking && removedIds.has(linking.from)) setLinking(null)
  }

  /**
   * Saves the whole change as one mutation, once drafts' files are uploaded, each then attached by its id. New items become item nodes where their drafts were, loaded in full; items
   * changed or newly linked load again, everywhere they're shown.
   */
  async function save() {
    setBusy(true)
    setSaveProblems([])
    try {
      const ids = await Promise.all(files.map(({ file }) => uploadBinary(file)))
      const binaryLinks = request.binaryLinks.map((l, i) => ({ ...l, binary: { type: 'ID', id: ids[i] } }))
      const response = await submitMutation({ ...request, binaryLinks })
      const itemIds = new Map(response.items.filter((r) => r.refId).map((r) => [r.refId, r.itemId]))
      const byId = new Map(nodes.map((n) => [n.id, n]))
      const touched = new Set(Object.keys(edits))
      for (const l of links) for (const id of [l.from, l.to]) if (byId.get(id)?.kind === 'item') touched.add(byId.get(id).item.itemId)
      for (const c of Object.values(linkChanges)) c.ends.forEach((id) => touched.add(id))
      // A deleted item's links go with it, and the items it was linked to aren't all known here: every item loads again.
      const deleting = Object.keys(deletes).length > 0
      const gone = new Set(nodes.filter((n) => n.kind === 'item' && deletes[n.item.itemId]).map((n) => n.id))
      setNodes((current) =>
        current
          .filter((n) => (n.kind !== 'draft' || n.typeName) && !gone.has(n.id))
          .map((n) => {
            if (n.kind === 'draft') {
              return { id: n.id, kind: 'item', x: n.x, y: n.y, z: n.z, item: { itemId: itemIds.get(`t${n.id}`), itemType: n.typeName, displayLabel: '' }, display: null, load: true }
            }
            if (n.kind === 'item' && (deleting || touched.has(n.item.itemId))) return { ...n, load: true, version: (n.version ?? 0) + 1 }
            return n
          }),
      )
      setLines((all) =>
        all.filter((l) => !linkChanges[l.id]?.removed && !gone.has(l.from) && !gone.has(l.to)).map((l) => {
          const c = linkChanges[l.id]
          if (!c) return l
          const changed = changedProperties(c.values, schema.items.find((t) => t.name === c.ownerType)?.links?.[c.name]?.properties ?? [])
          return { ...l, values: { ...l.values, ...changed } }
        }),
      )
      setLinks([])
      setEdits({})
      setLinkChanges({})
      setDeletes({})
    } catch (e) {
      setSaveProblems(e.problems?.length ? e.problems : [{ path: '', message: e.message }])
    } finally {
      setBusy(false)
    }
  }

  function discard() {
    files.forEach(({ node, name }) => node.binaries[name].forEach((f) => URL.revokeObjectURL(f.url)))
    setNodes((current) => current.filter((n) => n.kind !== 'draft'))
    setLinks([])
    setEdits({})
    setLinkChanges({})
    setDeletes({})
    setLinking(null)
    setSaveProblems([])
  }

  return {
    links,
    edits,
    linkChanges,
    deletes,
    linking,
    validation,
    problems: [...(validation?.problems ?? []), ...saveProblems],
    count,
    pending: count > 0 || drafts.length > 0,
    ready: count > 0 && !busy && validation?.ready === true,
    busy,
    edit,
    editLink,
    removeExistingLink,
    restoreLink,
    deleteItem,
    keepItem,
    startLink,
    finishLink,
    setLinkValue,
    removeLink,
    forget,
    save,
    discard,
  }
}
