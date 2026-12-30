/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchItem } from '../../global/api'
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { WaysView } from './WaysView'
import DisplayMenuView from './DisplayMenuView'
import { Field, Reasons } from './FieldView'
import { ItemDetails } from './ResultTileView'
import { typeColor } from './typeColor'
import { defaultDisplay, displayOptions } from './displayChoice'
import { dragNode } from './dragNode'
import { startResize } from './tileLayout'
import { useReportedSize } from './useReportedSize'

const MIN_SIZE = { width: 220, height: 120 }

/** The display with no links nested: an expanded item's links are on the canvas instead. */
function withoutLinks(display) {
  return { ...display, links: Object.fromEntries(Object.entries(display.links).map(([name, chosen]) => [name, { ...chosen, shown: false }])) }
}

/** What's displayed, but no properties: editing, they're fields instead. */
const withoutProperties = (display) => ({ ...display, properties: new Set() })

/** The item as it'll be once the pending change is saved: its own values, with those changed in their place. */
const withPending = (item, pending) => (pending ? { ...item, properties: { ...item.properties, ...pending.values } } : item)

/**
 * One item pulled out of a search onto the canvas: its type as the title bar, its label beside its own Display menu,
 * then what it shows. A result starts the way the search showed it; a linked item, which came without links of its
 * own, loads in full and starts from its type's default display. A snapshot of the item as it was when pulled out.
 * Expanded, its linked items are nodes of their own, joined to it by lines; collapsed, they're back as nested tiles. It
 * sizes to what it shows until resized by its grip; then what doesn't fit scrolls. Edited in place: its properties
 * become fields, and what's changed joins the pending change (`pending`: this item's changed values), marked until the
 * change is saved or discarded; its links can be added to from here too, and its links shown nested, edited or removed in
their boxes (linkChanges: their pending changes, by linkId). Whether it's being edited is the canvas's (node.editing),
so the lines it's at one end of know too. Deleted (deletes: itemId to true, the items the pending change deletes), it's
marked until the change is saved, when it leaves the canvas, or until it's kept; so are its tiles in other items. reasons: what the pending change still needs of it, shown under its label, with
the ways out the server offers (ways: [{ link, ways }]) as buttons.
linkState: while a link is being made, 'target' when it could be the far end, 'dim' when
 * it couldn't.
 */
function ItemNodeView({ node, schema, zoom, selected, pending, linkState, onMove, onFocus, onClose, onPullOut, onExpand, onCollapse, onEdit, onStartLink, reasons, ways, linkChanges, deletes, onDelete, onKeep, onToggleEdit, onEditLink, onRemoveLink, onRestoreLink, onSize }) {
  const type = schema?.items.find((t) => t.name === node.item.itemType)
  const [display, setDisplay] = useState(() => node.display ?? defaultDisplay(displayOptions(schema, type)))
  const [item, setItem] = useState(node.load ? null : node.item)
  const [error, setError] = useState(null)
  const editing = node.editing === true
  const deleted = deletes[node.item.itemId] === true
  // Loaded again whenever the canvas says it's changed (its version), after a save.
  useEffect(() => {
    if (!node.load) return
    fetchItem(node.item.itemType, node.item.itemId).then(setItem, (e) => setError(e.message))
  }, [node.load, node.version, node.item.itemType, node.item.itemId])

  const ref = useReportedSize(onSize)
  const [size, setSize] = useState(null)

  /** A link of this item's, as the pending change keeps it. */
  const linkOf = (link, name) => ({ linkId: link.linkId, ownerType: node.item.itemType, name, ends: [node.item.itemId, link.item.itemId] })

  const expandable = item && Object.entries(item.links ?? {}).some(([name, list]) => display.links[name]?.shown && list.length > 0)

  return (
    <item-node
      ref={ref}
      style={{ left: node.x, top: node.y, zIndex: node.z, ...size }}
      onPointerDown={onFocus}
      data-selected={selected ? '' : undefined}
      data-sized={size ? '' : undefined}
      data-tile-id={node.id}
      data-pending={pending ? '' : undefined}
      data-deleted={deleted ? '' : undefined}
      data-target={linkState === 'target' ? '' : undefined}
      data-dim={linkState === 'dim' ? '' : undefined}
    >
      <canvas-node-header data-item-type="" style={{ background: typeColor(node.item.itemType) }} onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>{node.item.itemType}</span>
        <canvas-node-buttons>
          <IconButton icon={editing ? 'check' : 'edit'} label={editing ? 'Done editing' : 'Edit'} onClick={onToggleEdit} disabled={!item || deleted} />
          {deleted ? (
            <IconButton icon="restore" label="Keep this item" onClick={onKeep} />
          ) : (
            <IconButton icon="trash" label="Delete this item" onClick={onDelete} />
          )}
          <IconButton
            icon={node.expanded ? 'collapse' : 'expand'}
            label={node.expanded ? 'Collapse linked items' : 'Expand linked items'}
            onClick={() => (node.expanded ? onCollapse() : onExpand(item, display))}
            disabled={!node.expanded && !expandable}
          />
          <IconButton icon="x" label="Close item" onClick={onClose} />
        </canvas-node-buttons>
      </canvas-node-header>
      <item-node-body>
        <item-node-label-row>
          <item-node-label>{(item ?? node.item).displayLabel}</item-node-label>
          <DisplayMenuView options={displayOptions(schema, type)} display={display} onChange={setDisplay} />
        </item-node-label-row>
        <Reasons reasons={Object.values(reasons ?? {}).flat()} />
        {item && !deleted && (
          <WaysView
            ways={ways}
            itemType={node.item.itemType}
            onLink={(name) => onStartLink(name, new Set((item.links?.[name] ?? []).map((l) => l.item.itemId)))}
            onDelete={onDelete}
          />
        )}
        {item && editing && (
          <item-node-fields>
            {type?.properties.map((p) => {
              const changed = pending && p.name in pending.values
              return (
                <change-field key={p.name} data-changed={changed ? '' : undefined}>
                  <Field
                    property={p}
                    value={changed ? pending.values[p.name] : item.properties[p.name]}
                    onChange={(v) => onEdit(p.name, v, item.properties[p.name])}
                  />
                </change-field>
              )
            })}
            {Object.keys(type?.links ?? {}).map((name) => (
              <draft-node-link key={name}>
                <Button variant="ghost-secondary" icon="plus" onClick={() => onStartLink(name, new Set((item.links?.[name] ?? []).map((l) => l.item.itemId)))}>
                  Link {name}
                </Button>
              </draft-node-link>
            ))}
          </item-node-fields>
        )}
        {item ? (
          <ItemDetails
            item={withPending(item, pending)}
            display={(editing ? withoutProperties : (d) => d)(node.expanded ? withoutLinks(display) : display)}
            pullOutLinked={(linked) => onPullOut(linked, null)}
            linkEdit={{
              type,
              changes: linkChanges,
              deletes,
              editing,
              onValue: (link, name, property, value, original) => onEditLink(linkOf(link, name), property, value, original),
              onRemove: (link, name) => onRemoveLink(linkOf(link, name)),
              onRestore: onRestoreLink,
            }}
          />
        ) : (
          <p className="search-node-none">{error ?? 'Loading…'}</p>
        )}
      </item-node-body>
      <search-node-grip
        onPointerDown={(e) => {
          onFocus()
          startResize(e, size ?? { width: ref.current.offsetWidth, height: ref.current.offsetHeight }, zoom, setSize, MIN_SIZE)
        }}
        aria-label="Resize item"
      />
    </item-node>
  )
}

export default ItemNodeView
