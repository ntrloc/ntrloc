import { useCallback, useEffect, useRef, useState } from 'react'
import { displayImageUrl } from '../../global/model/DisplayImage'
import { useUserSchemaModel } from '../../global/model/UserSchemaModel'
import { useWorkspace } from '../../global/viewmodel/useWorkspace'
import {
  buildDraft,
  buildPropertyDiff,
  editableGroupsFor,
  mergeEditableGroups,
  uploadFiles,
  withoutFiles,
} from '../search/itempane/ItemPaneViewModel'
import { fetchItemProjection, sendMutation, validateMutation } from '../search/searchpane/SearchDelegate'

// What's on the Inventory canvas, and the changes waiting to be saved there, all together in one
// mutation request (save).
//
// A node is { itemId, itemType, displayLabel, image, x, y }: an item appears once, so dropping it again moves
// it. `image` is the url of its display binary, when that's an image a browser can show (displayImageUrl), else null. A node for an item not created yet has `isNew`, a made-up id (also its refId in the request)
// and `draft`, its properties as filled in so far.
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
// `selection` is { kind: 'node' | 'link', id } or null. `errors` are what the server refused on the
// last save, each with the node or link it's about (`subject`), when it says. `guidance` is what the
// server says the changes still need before they can be saved (/api/mutation/validate), checked again
// whenever they change: { ready, requirements, problems }, or null with nothing to save.
export function useInventoryViewModel() {
  const { getCreatePropertyGroups, getLinkCreatePropertyGroups, getLinkEnds } = useUserSchemaModel()
  const sandboxId = useWorkspace().sandbox?.id ?? null
  const [nodes, setNodes] = useState([])
  const [links, setLinks] = useState([])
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

  const select = useCallback((kind, id) => setSelection(id ? { kind, id } : null), [])

  // Leaves the selection alone: only a click changes what's inspected.
  function dropItem(item, x, y) {
    const { itemId, itemType, displayLabel, displayBinary } = item
    const node = { itemId, itemType, displayLabel, image: displayImageUrl(displayBinary), x, y }
    setNodes((current) => [...current.filter((n) => n.itemId !== item.itemId), node])
  }

  // A node for a new item of this type, below the New item button, each a step down and right of
  // the last so they don't stack exactly.
  function addNewNode(itemType, at) {
    const step = counter.current++ % 10
    const itemId = `new-${counter.current}`
    // Starting from what the user's creator roles fill in.
    const draft = buildDraft(getCreatePropertyGroups(itemType))
    const position = at ?? { x: 40 + step * 24, y: 70 + step * 24 }
    setNodes((current) => [...current, { itemId, itemType, displayLabel: `New ${itemType}`, isNew: true, draft, ...position }])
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

  // Brings in the items `node` links to through `perspective` (UserSchemaModel.getLinkEnds), placing any
  // not on the canvas yet in a column to its right, and draws the links. Returns how many it found.
  async function expand(node, perspective) {
    const item = await fetchItemProjection(sandboxId, {
      itemTypeName: node.itemType,
      itemId: node.itemId,
      links: { [perspective.name]: { links: null } },
      properties: [],
      // Each node found shows its display binary's thumbnail, when it has one.
      includeDisplayBinary: true,
    })
    const found = (item?.links?.[perspective.name] ?? []).filter((l) => l.item)
    setNodes((current) => {
      const onCanvas = new Set(current.map((n) => n.itemId))
      // Stacked down a column to its right, below whatever is in that column already (an earlier expand's), a node
      // with an image taking the room its thumbnail needs.
      const x = node.x + 340
      const placed = current.filter((n) => Math.abs(n.x - x) < 200)
      let y = node.y
      const added = found
        .filter((l) => !onCanvas.has(l.item.itemId) && onCanvas.add(l.item.itemId))
        .map((l) => {
          const image = displayImageUrl(l.item.displayBinary)
          for (let clash = placed.find((n) => overlaps(n, y, image)); clash; clash = placed.find((n) => overlaps(n, y, image))) {
            y = clash.y + nodeHeight(clash)
          }
          const added = { itemId: l.item.itemId, itemType: l.item.itemType, displayLabel: l.item.displayLabel, image, x, y }
          placed.push(added)
          y += nodeHeight(added)
          return added
        })
      return [...current, ...added]
    })
    setLinks((current) => {
      const known = new Set(current.map((l) => l.id))
      const added = found
        .filter((l) => !known.has(l.linkId))
        .map((l) => ({
          id: l.linkId,
          from: node.itemId,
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

  const setNodeDraft = useCallback((itemId, key, value) => {
    setNodes((current) => current.map((n) => (n.itemId === itemId ? { ...n, draft: { ...n.draft, [key]: value } } : n)))
  }, [])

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

  const moveNode = useCallback((itemId, x, y) => {
    setNodes((current) => current.map((n) => (n.itemId === itemId ? { ...n, x, y } : n)))
  }, [])

  // Room a node takes up when placed, its gap below included: taller with a thumbnail (InventoryView.css).
  const nodeHeight = (n) => (n.image ? 213 : 72)
  const overlaps = (n, y, image) => y < n.y + nodeHeight(n) && n.y < y + nodeHeight({ image })

  // Display binaries that couldn't be loaded (the source is down, the file is gone): their nodes show none, rather
  // than a broken image, and a later read of the item doesn't bring them back.
  const failedImages = useRef(new Set())
  const dropImage = useCallback((itemId, url) => {
    failedImages.current.add(url)
    setNodes((current) => current.map((n) => (n.itemId === itemId && n.image === url ? { ...n, image: null } : n)))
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
  const removeNode = useCallback((itemId) => {
    setNodes((current) => current.filter((n) => n.itemId !== itemId))
    setLinks((current) => current.filter((l) => l.from !== itemId && l.to !== itemId))
    setSelection((current) => (current?.id === itemId ? null : current))
  }, [])

  const removeLink = useCallback((id) => {
    setLinks((current) => current.filter((l) => l.id !== id))
    setSelection((current) => (current?.id === id ? null : current))
  }, [])

  const newNodes = nodes.filter((n) => n.isNew)
  const newLinks = links.filter((l) => !l.saved)
  const changedLinks = links.filter(isChanged)
  const pendingCount = newNodes.length + newLinks.length + changedLinks.length

  // Drops the new items and links, and puts changed links back as they are on the server.
  function discardAll() {
    const dropped = new Set(newNodes.map((n) => n.itemId))
    setNodes((current) => current.filter((n) => !n.isNew))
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
      links: [
        ...newLinks.map((l) => ({
          type: 'CREATE',
          item: reference(l.from),
          perspectiveName: l.fromName,
          target: reference(l.to),
          properties: linkChanges(l),
        })),
        ...changedLinks.map((l) => ({ type: 'UPDATE', linkId: l.id, properties: linkChanges(l) })),
      ],
    }
  }

  // Checked again (after a pause) whenever what would be sent changes; an answer to an older request is dropped.
  // Chosen files are left out of the check: they have no id until they're uploaded on save.
  const requestKey = pendingCount > 0 ? JSON.stringify(buildRequest(), withoutFiles) : null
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
      await Promise.all(
        request.items.map(async (item) => {
          item.properties = await uploadFiles(item.properties ?? {})
        }),
      )
      const result = await sendMutation(request)
      if (!result.ok) {
        setErrors(result.errors.map((e) => ({ ...e, subject: subjectOf(e.path, newNodes, sentLinks, byId) })))
        return
      }
      // The new items' real ids, by the made-up ones they were sent with.
      const created = new Map(result.response.items.map((r) => [r.refId, r.itemId]))
      const real = (id) => created.get(id) ?? id
      // Each new link takes the id the server gave it, so expanding later doesn't draw it twice.
      const linkIds = new Map(newLinks.map((l, i) => [l.id, result.response.links[i]?.linkId ?? l.id]))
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
          return { itemId: real(itemId), itemType, displayLabel, image, x, y }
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

  const selectedNode = selection?.kind === 'node' ? (nodes.find((n) => n.itemId === selection.id) ?? null) : null
  const selectedLink = selection?.kind === 'link' ? (links.find((l) => l.id === selection.id) ?? null) : null
  return {
    nodes,
    links,
    selectedNode,
    selectedLink,
    select,
    dropItem,
    addNewNode,
    addLink,
    expand,
    setNodeDraft,
    setLinkDraft,
    setLinkTarget,
    moveNode,
    relabelNode,
    dropImage,
    removeNode,
    removeLink,
    isChanged,
    pendingCount,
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

// What a refusal's path ("items[1].properties.name", "links[0].properties.active") is about, as
// words: the new item, or the new or changed link, at that index in the request.
function subjectOf(path, newNodes, sentLinks, byId) {
  const item = /^items\[(\d+)\]/.exec(path ?? '')
  if (item) return newNodes[Number(item[1])]?.displayLabel
  const link = /^links\[(\d+)\]/.exec(path ?? '')
  if (link) {
    const l = sentLinks[Number(link[1])]
    return l && `${byId.get(l.from)?.displayLabel} ${l.fromName} ${byId.get(l.to)?.displayLabel}`
  }
  return undefined
}
