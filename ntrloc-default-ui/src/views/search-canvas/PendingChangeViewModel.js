/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useMemo, useState } from 'react'
import { uploadBinary } from '../../global/delegate/BinaryDelegate'
import { submitMutation, validateMutation } from '../../global/delegate/MutationDelegate'
import { releaseAdd } from './binaryModel'
import { alreadyLinked, changedProperties, changeRequest, isA, linkPropertiesOf, pendingBinaries, typeNameOf, typeOf } from './changeRequest'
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
 * or its removal; `deletes`, itemId to true for each existing item to delete; `binaryAdds` and `binaryChanges`, binaries
 * an existing item is to attach, and its held ones changed or detached (changeRequest). Saved, lines (setLines) lose the
 * links removed and take the values changed, and deleted items leave the canvas. Checked against the server as it
 * changes; `problems` and the validation's requirements say what it still needs. Files to attach are checked as files
 * (by name), counting toward their binary links' limits, and uploaded only when the change is saved.
 */
export function usePendingChangeViewModel(schema, nodes, setNodes, sizes, setLines) {
  const [links, setLinks] = useState([])
  const [edits, setEdits] = useState({})
  const [linkChanges, setLinkChanges] = useState({})
  const [deletes, setDeletes] = useState({})
  const [binaryAdds, setBinaryAdds] = useState({})
  const [binaryChanges, setBinaryChanges] = useState({})
  const [linking, setLinking] = useState(null)
  const [validation, setValidation] = useState(null)
  const [saveProblems, setSaveProblems] = useState([])
  const [busy, setBusy] = useState(false)

  const request = useMemo(
    () => (schema ? changeRequest(schema, { nodes, links, edits, linkChanges, deletes, binaryAdds, binaryChanges }) : null),
    [schema, nodes, links, edits, linkChanges, deletes, binaryAdds, binaryChanges],
  )
  const requestKey = JSON.stringify(request)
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

  /**
   * An existing item's property (at a path), changed; changed back to its own value, it's no longer part of the change.
   * definition: the property as the field had it (the revision the edit aims at may define it anew), which the value is
   * sent as.
   */
  function edit(item, name, value, original, definition) {
    setEdits((all) => {
      const entry = all[item.itemId] ?? { itemType: item.itemType, values: {}, definitions: {} }
      const values = { ...entry.values }
      const definitions = { ...entry.definitions }
      if (sameValue(value, original)) delete values[name]
      else values[name] = value
      if (definition) definitions[name] = definition
      const { [item.itemId]: _, ...others } = all
      return Object.keys(values).length ? { ...others, [item.itemId]: { ...entry, values, definitions } } : others
    })
  }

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

  /**
   * Binaries for an existing item to attach through a binary link (pending adds, binaryModel.newBinaryAdd). item: { itemId,
   * itemType }.
   */
  function addBinaries(item, name, adds) {
    setBinaryAdds((all) => {
      const entry = all[item.itemId] ?? { itemType: item.itemType, links: {} }
      return { ...all, [item.itemId]: { ...entry, links: { ...entry.links, [name]: [...(entry.links[name] ?? []), ...adds] } } }
    })
  }

  /** Changes one of an existing item's pending adds (`change(add)` gives it anew), or takes it out (`change` null). */
  function changeBinaryAdd(itemId, name, key, change) {
    setBinaryAdds((all) => {
      const entry = all[itemId]
      if (!entry) return all
      const adds = (entry.links[name] ?? []).flatMap((add) => {
        if (add.key !== key) return [add]
        if (change) return [change(add)]
        releaseAdd(add)
        return []
      })
      const links = { ...entry.links, [name]: adds }
      const { [itemId]: _, ...others } = all
      return Object.values(links).some((l) => l.length) ? { ...others, [itemId]: { ...entry, links } } : others
    })
  }

  const removeBinaryAdd = (itemId, name, key) => changeBinaryAdd(itemId, name, key, null)
  const setBinaryAddValue = (itemId, name, key, property, value) =>
    changeBinaryAdd(itemId, name, key, (add) => ({ ...add, values: { ...add.values, [property]: value } }))

  /**
   * A held binary's link property, changed; changed back, no longer part of the change. held: { linkId, itemId,
   * itemType, name }, the binary link as held by that item.
   */
  function editHeldBinary(held, property, value, original) {
    setBinaryChanges((all) => {
      const entry = all[held.linkId] ?? { ...held, values: {}, removed: false }
      const values = { ...entry.values }
      if (sameValue(value, original)) delete values[property]
      else values[property] = value
      return withLinkChange(all, held.linkId, { ...entry, values })
    })
  }

  /** A held binary, to be detached; it stays shown, marked, until the change is saved or it's kept. */
  function detachBinary(held) {
    setBinaryChanges((all) => ({ ...all, [held.linkId]: { ...(all[held.linkId] ?? held), values: {}, removed: true } }))
  }

  const keepBinary = (linkId) => setBinaryChanges((all) => withLinkChange(all, linkId, { ...all[linkId], removed: false }))

  /** Starts a link from a node; linkedIds: the items it's already linked to through this link, which can't be lit. */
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
    setBinaryChanges((all) => Object.fromEntries(Object.entries(all).filter(([, c]) => shown.has(c.itemId))))
    setBinaryAdds((all) =>
      Object.fromEntries(
        Object.entries(all).filter(([itemId, entry]) => {
          if (shown.has(itemId)) return true
          Object.values(entry.links).flat().forEach(releaseAdd)
          return false
        }),
      ),
    )
    if (linking && removedIds.has(linking.from)) setLinking(null)
  }

  /**
   * Saves the whole change as one mutation, once the files it attaches are uploaded, each then attached by its id. New
   * items become item nodes where their drafts were, loaded in full; items changed or newly linked load again,
   * everywhere they're shown.
   */
  async function save() {
    setBusy(true)
    setSaveProblems([])
    try {
      // The request lists files to upload in pendingBinaries' order.
      const files = pendingBinaries(nodes, binaryAdds, deletes).filter(({ add }) => add.file).map(({ add }) => add.file)
      const ids = await Promise.all(files.map((file) => uploadBinary(file)))
      let next = 0
      const binaryLinks = request.binaryLinks.map((l) => (l.binary?.type === 'FILE' ? { ...l, binary: { type: 'ID', id: ids[next++] } } : l))
      const response = await submitMutation({ ...request, binaryLinks })
      const itemIds = new Map(response.items.filter((r) => r.refId).map((r) => [r.refId, r.itemId]))
      const byId = new Map(nodes.map((n) => [n.id, n]))
      const touched = new Set(Object.keys(edits))
      for (const l of links) for (const id of [l.from, l.to]) if (byId.get(id)?.kind === 'item') touched.add(byId.get(id).item.itemId)
      for (const c of Object.values(linkChanges)) c.ends.forEach((id) => touched.add(id))
      Object.keys(binaryAdds).forEach((id) => touched.add(id))
      Object.values(binaryChanges).forEach((c) => touched.add(c.itemId))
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
      pendingBinaries(nodes, binaryAdds).forEach(({ add }) => releaseAdd(add))
      setBinaryAdds({})
      setBinaryChanges({})
    } catch (e) {
      setSaveProblems(e.problems?.length ? e.problems : [{ path: '', message: e.message }])
    } finally {
      setBusy(false)
    }
  }

  function discard() {
    pendingBinaries(nodes, binaryAdds).forEach(({ add }) => releaseAdd(add))
    setNodes((current) => current.filter((n) => n.kind !== 'draft'))
    setLinks([])
    setEdits({})
    setLinkChanges({})
    setDeletes({})
    setBinaryAdds({})
    setBinaryChanges({})
    setLinking(null)
    setSaveProblems([])
  }

  return {
    links,
    edits,
    linkChanges,
    deletes,
    binaryAdds,
    binaryChanges,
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
    addBinaries,
    removeBinaryAdd,
    setBinaryAddValue,
    editHeldBinary,
    detachBinary,
    keepBinary,
    startLink,
    finishLink,
    setLinkValue,
    removeLink,
    forget,
    save,
    discard,
  }
}
