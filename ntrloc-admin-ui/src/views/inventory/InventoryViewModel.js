/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCallback, useEffect, useRef, useState } from 'react'
import { displayImageUrl } from '../../global/model/DisplayImage'
import { useUserSchemaModel } from '../../global/model/UserSchemaModel'
import { useWorkspace } from '../../global/viewmodel/useWorkspace'
import {
  buildDraft,
  buildPropertyDiff,
  editableGroupsFor,
  mergeEditableGroups,
} from '../search/itempane/ItemPaneViewModel'
import {
  fetchItemProjection,
  fetchLinkedItems,
  sendMutation,
  uploadBinary,
  validateMutation,
} from '../search/searchpane/SearchDelegate'

// What's on the Inventory canvas, and the changes waiting to be saved there, all together in one
// mutation request (save).
//
// A node is an item or a binary, each on the canvas once, by its `id`: the item's or the binary's (both UUIDs, so they
// never clash). An item node is { id, itemId, itemType, displayLabel, image, x, y }; dropping it again moves it. `image`
// is the url of its display binary, when that's an image a browser can show (displayImageUrl), else null. A binary node
// is { id, kind: 'binary', binaryId, binary, path, displayLabel, image, x, y }: `binary` as projected (its type, content
// facts, provenance and properties), `image` its content when a browser can show it, and `path` how it was reached --
// { itemId, itemType, linkName, hops }, the item holding the binary it comes from, that item's binary link, and the
// binary links followed from there -- since its content and its own links are read through that item.
//
// A node for an item not created yet has `isNew`, a made-up id (also its refId in the request)
// and `draft`, its properties as filled in so far, and `binaries`, the files it's to hold: each { key, link, file, binaryId,
// failed, draft }, `link` the binary link's name, `binaryId` set once the file is uploaded (as soon as it's chosen, so
// the guidance can check it), `draft` the link's properties.
//
// A link is { id, from, to, fromType, fromName, toName, draft, saved, properties, edit, conformance, target }: from
// and to are node ids, fromType the from node's type (fromType and fromName name the link in the user schema),
// fromName and toName what each end of the link is called on its own side, draft the link's properties as filled in.
// Until saved, it's waiting to be created. Once saved -- or brought in from the server (expand) -- its id is the
// server's, `properties` are its values there, and `edit` and `conformance` are what the read of its item says of it
// (docs/ntrloc-schema-evolution-plan.md step 5.7): its properties at its own revision, what this user may change, and
// what it lacks for each newer revision. `target` is the revision an edit of it aims at (null: its own). A draft that
// differs from its values is a change waiting to be saved (isChanged).
//
// What may be set when creating an item or adding a link comes from the user schema (the create schema); editing a
// saved link, from its own edit.
//
// A binary link on the canvas -- an item's to a binary, or between two binaries -- is { id, kind: 'item' | 'binary',
// from, to, fromName, properties }: read-only, as the server has it.
//
// `selection` is { kind: 'node' | 'link' | 'binaryLink', id } or null. `errors` are what the server refused on the
// last save, each with the node or link it's about (`subject`), when it says. `guidance` is what the
// server says the changes still need before they can be saved (/api/mutation/validate), checked again
// whenever they change: { ready, requirements, problems }, or null with nothing to save.
export function useInventoryViewModel() {
  const { getCreatePropertyGroups, getLinkCreatePropertyGroups, getLinkEnds, getCreateBinaryLinks } =
    useUserSchemaModel()
  const sandboxId = useWorkspace().sandbox?.id ?? null
  const [nodes, setNodes] = useState([])
  const [links, setLinks] = useState([])
  const [binaryLinks, setBinaryLinks] = useState([])
  const [selection, setSelection] = useState(null)
  const [errors, setErrors] = useState(null)
  const [saving, setSaving] = useState(false)
  const [guidance, setGuidance] = useState(null)
  const counter = useRef(0)
  const checks = useRef(0)

  // A link's property groups, with these values: what may be set when adding it, until it's saved; then its own edit
  // at the revision the edit aims at.
  const linkGroups = (l, values) =>
    l.saved
      ? editableGroupsFor({ edit: l.edit, properties: values ?? {} }, l.target ?? null)
      : mergeEditableGroups(getLinkCreatePropertyGroups(l.fromType, l.fromName), values ?? {})
  // A new link's properties, or the changes to a saved one's, as a create or update sends them.
  const linkChanges = (l) => buildPropertyDiff(linkGroups(l, l.properties), l.draft)
  // A new item's properties as filled in, against none.
  const itemProperties = (n) => buildPropertyDiff(mergeEditableGroups(getCreatePropertyGroups(n.itemType), {}), n.draft)
  const isChanged = (l) => l.saved && Object.keys(linkChanges(l)).length > 0
  // What may be set on a new item's binary link, by the link's name.
  const binaryLinkGroups = (n, linkName) =>
    getCreateBinaryLinks(n.itemType).find((l) => l.name === linkName)?.groups ?? []

  const select = useCallback((kind, id) => setSelection(id ? { kind, id } : null), [])

  // Leaves the selection alone: only a click changes what's inspected.
  function dropItem(item, x, y) {
    const { itemId, itemType, displayLabel, displayBinary } = item
    const node = { id: itemId, itemId, itemType, displayLabel, image: displayImageUrl(displayBinary), x, y }
    setNodes((current) => [...current.filter((n) => n.id !== itemId), node])
  }

  // A node for a new item of this type, below the New item button, each a step down and right of
  // the last so they don't stack exactly.
  function addNewNode(itemType, at) {
    const step = counter.current++ % 10
    const itemId = `new-${counter.current}`
    // Starting from what the user's creator roles fill in.
    const draft = buildDraft(getCreatePropertyGroups(itemType))
    const position = at ?? { x: 40 + step * 24, y: 70 + step * 24 }
    setNodes((current) => [
      ...current,
      { id: itemId, itemId, itemType, displayLabel: `New ${itemType}`, isNew: true, draft, binaries: [], ...position },
    ])
    select('node', itemId)
    return itemId
  }

  // For guidance: link `fromId` through its list `linkName` to a new item of `itemType`, placed to its right.
  function addNewLinked(fromId, linkName, itemType) {
    const from = nodes.find((n) => n.itemId === fromId)
    const option = getLinkEnds(from.itemType).find((e) => e.name === linkName)
    const itemId = addNewNode(itemType, { x: from.x + 340, y: from.y })
    addLink(fromId, itemId, option)
    select('node', itemId)
  }

  // For guidance: link `fromId` through `linkName` to an existing item (from a projection), placed to its right.
  function addExistingLinked(fromId, linkName, item) {
    const from = nodes.find((n) => n.itemId === fromId)
    const option = getLinkEnds(from.itemType).find((e) => e.name === linkName)
    if (!nodes.some((n) => n.itemId === item.itemId)) dropItem(item, from.x + 340, from.y + 90)
    addLink(fromId, item.itemId, option)
  }

  function addLink(from, to, option) {
    const id = `link-${++counter.current}`
    // `option` is a link end of the from node's type (UserSchemaModel.getLinkOptions).
    const draft = buildDraft(getLinkCreatePropertyGroups(option.typeName, option.name))
    setLinks((current) => [
      ...current,
      { id, from, to, fromType: option.typeName, fromName: option.name, toName: option.reverse, draft, saved: false },
    ])
    select('link', id)
  }

  // Adds the nodes found from `from` that aren't on the canvas yet, stacked down a column to its right, below whatever is
  // in that column already (an earlier expand's), a node with an image taking the room its thumbnail needs.
  function placeFrom(from, found) {
    setNodes((current) => {
      const onCanvas = new Set(current.map((n) => n.id))
      const x = from.x + 340
      const placed = current.filter((n) => Math.abs(n.x - x) < 200)
      let y = from.y
      const added = found
        .filter((n) => !onCanvas.has(n.id) && onCanvas.add(n.id))
        .map((n) => {
          for (
            let clash = placed.find((p) => overlaps(p, y, n.image));
            clash;
            clash = placed.find((p) => overlaps(p, y, n.image))
          ) {
            y = clash.y + nodeHeight(clash)
          }
          const node = { ...n, x, y }
          placed.push(node)
          y += nodeHeight(node)
          return node
        })
      return [...current, ...added]
    })
  }

  // Brings in the items `node` links to through `perspective` (UserSchemaModel.getLinkEnds), and draws the links.
  // Returns how many it found.
  async function expand(node, perspective) {
    const item = await fetchItemProjection(sandboxId, {
      itemTypeName: node.itemType,
      itemId: node.itemId,
      links: { [perspective.name]: { links: null } },
      binaries: {},
      properties: [],
      // Each node found shows its display binary's thumbnail, when it has one.
      includeDisplayBinary: true,
    })
    const found = (item?.links?.[perspective.name] ?? []).filter((l) => l.item)
    placeFrom(
      node,
      found.map((l) =>
        itemNode(l.item.itemId, l.item.itemType, l.item.displayLabel, displayImageUrl(l.item.displayBinary)),
      ),
    )
    setLinks((current) => {
      const known = new Set(current.map((l) => l.id))
      const added = found
        .filter((l) => !known.has(l.linkId))
        .map((l) => ({
          id: l.linkId,
          from: node.id,
          to: l.item.itemId,
          fromType: node.itemType,
          fromName: perspective.name,
          toName: perspective.reverse,
          draft: buildDraft(editableGroupsFor(l, null)),
          properties: l.properties,
          edit: l.edit,
          conformance: l.conformance,
          target: null,
          saved: true,
        }))
      return [...current, ...added]
    })
    return found.length
  }

  // Draws binary links not on the canvas yet.
  function addBinaryLinks(added) {
    setBinaryLinks((current) => {
      const known = new Set(current.map((l) => l.id))
      return [...current, ...added.filter((l) => !known.has(l.id) && known.add(l.id))]
    })
  }

  // Brings in the binaries an item node holds through its binary link `linkName`, and draws the links. Returns how many
  // it found.
  async function expandBinaryLink(node, linkName) {
    const item = await fetchItemProjection(sandboxId, {
      itemTypeName: node.itemType,
      itemId: node.itemId,
      links: {},
      binaries: { [linkName]: {} },
      properties: [],
    })
    const held = item?.binaries?.[linkName] ?? []
    const path = { itemId: node.itemId, itemType: node.itemType, linkName, hops: [] }
    placeFrom(
      node,
      held.map((h) => binaryNode(h, path)),
    )
    addBinaryLinks(
      held.map((h) => ({
        id: h.link.linkId,
        kind: 'item',
        from: node.id,
        to: h.binaryId,
        fromName: linkName,
        properties: h.link.properties,
      })),
    )
    return held.length
  }

  // Brings in the binaries a binary node links to through its binary link `perspectiveName`, read through the item its
  // path starts from, and draws the links. Returns how many it found.
  async function expandBinaries(node, perspectiveName) {
    const { itemId, itemType, linkName, hops } = node.path
    const follow = (names) => (names.length === 0 ? {} : { links: { [names[0]]: follow(names.slice(1)) } })
    const item = await fetchItemProjection(sandboxId, {
      itemTypeName: itemType,
      itemId,
      links: {},
      binaries: { [linkName]: follow([...hops, perspectiveName]) },
      properties: [],
    })
    // Down the path to this binary, then across the link.
    let reached = item?.binaries?.[linkName] ?? []
    for (const hop of hops) reached = reached.flatMap((b) => (b.links?.[hop] ?? []).map((l) => l.binary))
    const links = reached.find((b) => b.binaryId === node.binaryId)?.links?.[perspectiveName] ?? []
    const path = { ...node.path, hops: [...hops, perspectiveName] }
    placeFrom(
      node,
      links.map((l) => binaryNode(l.binary, path)),
    )
    addBinaryLinks(
      links.map((l) => ({
        id: l.linkId,
        kind: 'binary',
        from: node.id,
        to: l.binary.binaryId,
        fromName: perspectiveName,
        properties: l.properties,
      })),
    )
    return links.length
  }

  // Brings in the items holding a binary node's binary, as far as the user may see, and draws their links to it.
  // Returns how many it found.
  async function expandLinkedItems(node) {
    const { items } = await fetchLinkedItems({ binaryId: node.binaryId })
    placeFrom(
      node,
      items.map((i) => itemNode(i.itemId, i.itemType, i.displayLabel, null)),
    )
    addBinaryLinks(
      items.map((i) => ({
        id: i.linkId,
        kind: 'item',
        from: i.itemId,
        to: node.id,
        fromName: i.binaryLink,
        properties: null,
      })),
    )
    return items.length
  }

  const setNodeDraft = useCallback((itemId, key, value) => {
    setNodes((current) => current.map((n) => (n.itemId === itemId ? { ...n, draft: { ...n.draft, [key]: value } } : n)))
  }, [])

  // A new item's binaries: `change` turns its list into the next one.
  const changeBinaries = useCallback((itemId, change) => {
    setNodes((current) => current.map((n) => (n.itemId === itemId ? { ...n, binaries: change(n.binaries ?? []) } : n)))
  }, [])

  // A file for a new item to hold through `linkName`, uploaded now.
  function addNodeBinary(itemId, linkName, file) {
    const node = nodes.find((n) => n.itemId === itemId)
    const key = `binary-${++counter.current}`
    const draft = buildDraft(binaryLinkGroups(node, linkName))
    changeBinaries(itemId, (binaries) => [
      ...binaries,
      { key, link: linkName, file, binaryId: null, failed: null, draft },
    ])
    const settle = (change) =>
      changeBinaries(itemId, (binaries) => binaries.map((b) => (b.key === key ? { ...b, ...change } : b)))
    uploadBinary(file).then(
      (binaryId) => settle({ binaryId }),
      (e) => settle({ failed: e.message }),
    )
  }

  const setNodeBinaryDraft = useCallback(
    (itemId, key, propertyKey, value) =>
      changeBinaries(itemId, (binaries) =>
        binaries.map((b) => (b.key === key ? { ...b, draft: { ...b.draft, [propertyKey]: value } } : b)),
      ),
    [changeBinaries],
  )

  const removeNodeBinary = useCallback(
    (itemId, key) => changeBinaries(itemId, (binaries) => binaries.filter((b) => b.key !== key)),
    [changeBinaries],
  )

  const setLinkDraft = useCallback((id, key, value) => {
    setLinks((current) => current.map((l) => (l.id === id ? { ...l, draft: { ...l.draft, [key]: value } } : l)))
  }, [])

  // Which revision an edit of a saved link aims at (null: its own); the draft starts again from its values there.
  const setLinkTarget = useCallback((id, revision) => {
    setLinks((current) =>
      current.map((l) => {
        if (l.id !== id) return l
        const target = revision === l.edit?.revision ? null : revision
        return { ...l, target, draft: buildDraft(editableGroupsFor({ edit: l.edit, properties: l.properties ?? {} }, target)) }
      }),
    )
  }, [])

  const moveNode = useCallback((id, x, y) => {
    setNodes((current) => current.map((n) => (n.id === id ? { ...n, x, y } : n)))
  }, [])

  // Room a node takes up when placed, its gap below included: taller with a thumbnail (InventoryView.css).
  const nodeHeight = (n) => (n.image ? 213 : 72)
  const overlaps = (n, y, image) => y < n.y + nodeHeight(n) && n.y < y + nodeHeight({ image })

  // Display binaries that couldn't be loaded (the source is down, the file is gone): their nodes show none, rather
  // than a broken image, and a later read of the item doesn't bring them back.
  const failedImages = useRef(new Set())
  const dropImage = useCallback((id, url) => {
    failedImages.current.add(url)
    setNodes((current) => current.map((n) => (n.id === id && n.image === url ? { ...n, image: null } : n)))
  }, [])

  // An item read again (the inspector's load, or after a save): its label and display binary as they are now.
  const relabelNode = useCallback((itemId, displayLabel, displayBinary) => {
    const url = displayImageUrl(displayBinary)
    const image = failedImages.current.has(url) ? null : url
    setNodes((current) =>
      current.some((n) => n.itemId === itemId && (n.displayLabel !== displayLabel || n.image !== image))
        ? current.map((n) => (n.itemId === itemId ? { ...n, displayLabel, image } : n))
        : current,
    )
  }, [])

  // Takes the node off the canvas, with the links drawn to it.
  const removeNode = useCallback((id) => {
    setNodes((current) => current.filter((n) => n.id !== id))
    setLinks((current) => current.filter((l) => l.from !== id && l.to !== id))
    setBinaryLinks((current) => current.filter((l) => l.from !== id && l.to !== id))
    setSelection((current) => (current?.id === id ? null : current))
  }, [])

  const removeLink = useCallback((id) => {
    setLinks((current) => current.filter((l) => l.id !== id))
    setSelection((current) => (current?.id === id ? null : current))
  }, [])

  const newNodes = nodes.filter((n) => n.isNew)
  const newLinks = links.filter((l) => !l.saved)
  const changedLinks = links.filter(isChanged)
  const pendingCount = newNodes.length + newLinks.length + changedLinks.length
  // New items' files uploaded and ready to attach, in the order they're sent; and whether any is still uploading.
  const newBinaries = newNodes.flatMap((n) =>
    (n.binaries ?? []).filter((b) => b.binaryId).map((b) => ({ node: n, binary: b })),
  )
  const uploading = newNodes.some((n) => (n.binaries ?? []).some((b) => !b.binaryId && !b.failed))

  // Drops the new items and links, and puts changed links back as they are on the server.
  function discardAll() {
    const dropped = new Set(newNodes.map((n) => n.itemId))
    setNodes((current) => current.filter((n) => !n.isNew))
    setBinaryLinks((current) => current.filter((l) => !dropped.has(l.from)))
    setLinks((current) =>
      current
        .filter((l) => l.saved && !dropped.has(l.from) && !dropped.has(l.to))
        .map((l) => ({ ...l, draft: buildDraft(linkGroups(l, l.properties)) })),
    )
    setSelection(null)
    setErrors(null)
  }

  // Empties the canvas: what's on it was seen by someone else.
  function clearAll() {
    setNodes([])
    setLinks([])
    setBinaryLinks([])
    setSelection(null)
    setErrors(null)
  }

  // Everything waiting, as one mutation request: new items by their made-up ids (refIds), then new and
  // changed links.
  function buildRequest() {
    const byId = new Map(nodes.map((n) => [n.itemId, n]))
    const reference = (itemId) =>
      byId.get(itemId)?.isNew ? { type: 'NEW', refId: itemId } : { type: 'EXISTING', itemId }
    return {
      items: newNodes.map((n) => ({
        type: 'CREATE',
        refId: n.itemId,
        itemTypeName: n.itemType,
        properties: itemProperties(n),
      })),
      itemLinks: [
        ...newLinks.map((l) => ({
          type: 'CREATE',
          item: reference(l.from),
          perspectiveName: l.fromName,
          target: reference(l.to),
          properties: linkChanges(l),
        })),
        ...changedLinks.map((l) => ({ type: 'UPDATE', linkId: l.id, properties: linkChanges(l) })),
      ],
      binaryLinks: newBinaries.map(({ node, binary }) => ({
        type: 'CREATE',
        item: { type: 'NEW', refId: node.itemId },
        perspectiveName: binary.link,
        binaryId: binary.binaryId,
        properties: buildPropertyDiff(mergeEditableGroups(binaryLinkGroups(node, binary.link), {}), binary.draft),
      })),
    }
  }

  // Checked again (after a pause) whenever what would be sent changes; an answer to an older request is dropped.
  // A file still uploading is left out of the check until it has its id.
  const requestKey = pendingCount > 0 ? JSON.stringify(buildRequest()) : null
  useEffect(() => {
    const check = ++checks.current
    if (!requestKey) return undefined
    const timer = setTimeout(() => {
      validateMutation(JSON.parse(requestKey))
        .then((result) => check === checks.current && setGuidance(result))
        .catch((e) => check === checks.current && setGuidance({ ready: false, problems: [{ path: '', message: e.message }] }))
    }, 250)
    return () => clearTimeout(timer)
  }, [requestKey])

  async function save() {
    const byId = new Map(nodes.map((n) => [n.itemId, n]))
    const request = buildRequest()
    const sentLinks = [...newLinks, ...changedLinks]
    // Each link's values once saved: what was sent, over what it had.
    const savedValues = new Map(sentLinks.map((l) => [l.id, mergeValues(l.properties ?? {}, linkChanges(l))]))

    setSaving(true)
    setErrors(null)
    try {
      const result = await sendMutation(request)
      if (!result.ok) {
        setErrors(
          result.errors.map((e) => ({ ...e, subject: subjectOf(e.path, newNodes, sentLinks, newBinaries, byId) })),
        )
        return
      }
      // The new items' real ids, by the made-up ones they were sent with.
      const created = new Map(result.response.items.map((r) => [r.refId, r.itemId]))
      const real = (id) => created.get(id) ?? id
      // Each new link takes the id the server gave it, so expanding later doesn't draw it twice.
      const linkIds = new Map(newLinks.map((l, i) => [l.id, result.response.itemLinks[i]?.linkId ?? l.id]))
      // What the server now says of each link sent: its values, revision and edit, read with its item. The canvas
      // takes the real ids only after, all at once: nodes and links must never refer to each other by different ids.
      let reread = new Map()
      try {
        reread = await rereadLinks(
          sentLinks.map((l) => ({ ...l, id: linkIds.get(l.id) ?? l.id, from: real(l.from) })),
          (itemId) => byId.get(itemId)?.itemType,
        )
      } catch (e) {
        setErrors([{ path: '', message: `Saved, but its links couldn't be read back: ${e.message}` }])
      }
      setNodes((current) =>
        current.map((n) => {
          if (!n.isNew) return n
          const { itemId, itemType, displayLabel, image, x, y } = n
          return { ...itemNode(real(itemId), itemType, displayLabel, image), x, y }
        }),
      )
      setLinks((current) =>
        current.map((l) => {
          const id = linkIds.get(l.id) ?? l.id
          const fresh = reread.get(id)
          const properties = fresh?.properties ?? savedValues.get(l.id) ?? l.properties
          const edit = fresh?.edit ?? l.edit
          return {
            ...l,
            id,
            from: real(l.from),
            to: real(l.to),
            saved: true,
            properties,
            edit,
            conformance: fresh ? fresh.conformance : l.conformance,
            target: fresh ? null : l.target,
            draft: fresh ? buildDraft(editableGroupsFor({ edit, properties }, null)) : l.draft,
          }
        }),
      )
      setSelection((current) => current && { ...current, id: linkIds.get(current.id) ?? real(current.id) })
    } catch (e) {
      setErrors([{ path: '', message: e.message }])
    } finally {
      setSaving(false)
    }
  }

  // Reads each from-item once, with the links of the names the given links have, and returns those links by id.
  async function rereadLinks(sent, itemTypeOf) {
    const byItem = new Map()
    for (const l of sent) {
      const names = byItem.get(l.from) ?? { itemType: l.fromType ?? itemTypeOf(l.from), names: new Set() }
      names.names.add(l.fromName)
      byItem.set(l.from, names)
    }
    const found = new Map()
    await Promise.all(
      [...byItem].map(async ([itemId, { itemType, names }]) => {
        const item = await fetchItemProjection(sandboxId, {
          itemTypeName: itemType,
          itemId,
          links: Object.fromEntries([...names].map((name) => [name, { links: null }])),
          properties: [],
        })
        Object.values(item?.links ?? {}).forEach((list) => list.forEach((link) => found.set(link.linkId, link)))
      }),
    )
    return found
  }

  const selectedNode = selection?.kind === 'node' ? (nodes.find((n) => n.id === selection.id) ?? null) : null
  const selectedLink = selection?.kind === 'link' ? (links.find((l) => l.id === selection.id) ?? null) : null
  const selectedBinaryLink =
    selection?.kind === 'binaryLink' ? (binaryLinks.find((l) => l.id === selection.id) ?? null) : null
  return {
    nodes,
    links,
    binaryLinks,
    selectedNode,
    selectedLink,
    selectedBinaryLink,
    select,
    dropItem,
    addNewNode,
    addLink,
    expand,
    expandBinaryLink,
    expandBinaries,
    expandLinkedItems,
    setNodeDraft,
    addNodeBinary,
    setNodeBinaryDraft,
    removeNodeBinary,
    setLinkDraft,
    setLinkTarget,
    moveNode,
    relabelNode,
    dropImage,
    removeNode,
    removeLink,
    isChanged,
    pendingCount,
    uploading,
    saving,
    errors,
    // Nothing to save, nothing to say.
    guidance: requestKey ? guidance : null,
    addNewLinked,
    addExistingLinked,
    save,
    discardAll,
    clearAll,
  }
}

const itemNode = (itemId, itemType, displayLabel, image) => ({ id: itemId, itemId, itemType, displayLabel, image })

const showsAsImage = (mimeType) => Boolean(mimeType?.startsWith('image/')) && mimeType !== 'image/tiff'

// A binary as projected, reached through `path`, as a node: labelled by its binary type, its content as its image when
// a browser can show it. The links it was reached by and leads on to stay off the node; they're drawn as links.
function binaryNode(binary, path) {
  const own = Object.fromEntries(Object.entries(binary).filter(([key]) => key !== 'link' && key !== 'links'))
  return {
    id: binary.binaryId,
    kind: 'binary',
    binaryId: binary.binaryId,
    binary: own,
    path,
    displayLabel: binary.binaryType,
    image: showsAsImage(binary.mimeType) ? binary.url : null,
  }
}

// `values` with `changes` laid over them: a nested group merges, a null clears.
function mergeValues(values, changes) {
  const merged = { ...values }
  for (const [key, value] of Object.entries(changes)) {
    if (value === null) delete merged[key]
    else if (typeof value === 'object' && !Array.isArray(value) && typeof merged[key] === 'object')
      merged[key] = mergeValues(merged[key], value)
    else merged[key] = value
  }
  return merged
}

// What a refusal's path ("items[1].properties.name", "itemLinks[0].properties.active", "binaryLinks[0].binaryId") is
// about, as words: the new item, the new or changed link, or the new item's binary, at that index in the request.
function subjectOf(path, newNodes, sentLinks, newBinaries, byId) {
  const item = /^items\[(\d+)\]/.exec(path ?? '')
  if (item) return newNodes[Number(item[1])]?.displayLabel
  const binary = /^binaryLinks\[(\d+)\]/.exec(path ?? '')
  if (binary) {
    const b = newBinaries[Number(binary[1])]
    return b && `${b.node.displayLabel} ${b.binary.link} ${b.binary.file.name}`
  }
  const link = /^itemLinks\[(\d+)\]/.exec(path ?? '')
  if (link) {
    const l = sentLinks[Number(link[1])]
    return l && `${byId.get(l.from)?.displayLabel} ${l.fromName} ${byId.get(l.to)?.displayLabel}`
  }
  return undefined
}
