/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchItem } from '../../global/delegate/ProjectionDelegate'
import { defaultDisplay, displayOptions } from './displayChoice'

/** The display with no links nested: an expanded item's links are on the canvas instead. */
function withoutLinks(display) {
  return { ...display, links: Object.fromEntries(Object.entries(display.links).map(([name, chosen]) => [name, { ...chosen, shown: false }])) }
}

/** What's displayed, but no properties: editing, they're fields instead. */
const withoutProperties = (display) => ({ ...display, properties: new Set() })

/** The item as it'll be once the pending change is saved: its own values, with those changed in their place. */
const withPending = (item, pending) => (pending ? { ...item, properties: { ...item.properties, ...pending.values } } : item)

/**
 * One item node: its type, the item (as pulled out, or loaded in full, again with each new node.version), what it
 * displays, and what it shows given that, its pending values (`pending`) and whether it's expanded or being edited.
 * deletes: the items the pending change deletes.
 */
export function useItemNodeViewModel(node, schema, pending, deletes) {
  const type = schema?.items.find((t) => t.name === node.item.itemType)
  const [display, setDisplay] = useState(() => node.display ?? defaultDisplay(displayOptions(schema, type)))
  const [item, setItem] = useState(node.load ? null : node.item)
  const [error, setError] = useState(null)
  const editing = node.editing === true

  useEffect(() => {
    if (!node.load) return
    fetchItem(node.item.itemType, node.item.itemId).then(setItem, (e) => setError(e.message))
  }, [node.load, node.version, node.item.itemType, node.item.itemId])

  /** A link of this item's, as the pending change keeps it. */
  const linkOf = (link, name) => ({ linkId: link.linkId, ownerType: node.item.itemType, name, ends: [node.item.itemId, link.item.itemId] })

  const shownDisplay = (editing ? withoutProperties : (d) => d)(node.expanded ? withoutLinks(display) : display)

  return {
    type,
    options: displayOptions(schema, type),
    display,
    setDisplay,
    item,
    error,
    editing,
    deleted: deletes[node.item.itemId] === true,
    expandable: item && Object.entries(item.links ?? {}).some(([name, list]) => display.links[name]?.shown && list.length > 0),
    shownItem: item && withPending(item, pending),
    shownDisplay,
    linkOf,
    linkedIds: (name) => new Set((item?.links?.[name] ?? []).map((l) => l.item.itemId)),
  }
}
