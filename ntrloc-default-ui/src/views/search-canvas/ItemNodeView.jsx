/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { useState } from 'react'
import DisplayMenuView from './DisplayMenuView'
import { dragNode } from './dragNode'
import { Field, Reasons } from './FieldView'
import { useItemNodeViewModel } from './ItemNodeViewModel'
import { ItemDetails } from './ResultTileView'
import { startResize } from './tileLayout'
import { typeColor } from './typeColor'
import { useReportedSize } from './useReportedSize'
import { WaysView } from './WaysView'

const MIN_SIZE = { width: 220, height: 120 }

/**
 * One item on the canvas: its type as the title bar, its label beside its own Display menu, then what it shows (a
 * snapshot, loaded again after a save). Expanded, its linked items are nodes of their own, joined to it by lines. It
 * sizes to what it shows until resized by its grip. In edit mode (node.editing, the canvas's) its properties are fields
 * and its links' boxes edit or remove them; what's changed joins the pending change (pending: its changed values;
 * linkChanges: its links', by linkId) and is marked until saved or discarded. Deleted (deletes), it's marked until saved
 * or kept. reasons and ways: what the pending change needs of it, and the server's ways out. linkState: while a link is
 * being made, 'target' or 'dim'.
 */
function ItemNodeView({ node, schema, zoom, selected, pending, linkState, onMove, onFocus, onClose, onPullOut, onExpand, onCollapse, onEdit, onStartLink, reasons, ways, linkChanges, deletes, onDelete, onKeep, onToggleEdit, onEditLink, onRemoveLink, onRestoreLink, onSize }) {
  const vm = useItemNodeViewModel(node, schema, pending, deletes)
  const { type, item, display, editing, deleted } = vm
  const ref = useReportedSize(onSize)
  const [size, setSize] = useState(null)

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
            disabled={!node.expanded && !vm.expandable}
          />
          <IconButton icon="x" label="Close item" onClick={onClose} />
        </canvas-node-buttons>
      </canvas-node-header>
      <item-node-body>
        <item-node-label-row>
          <item-node-label>{(item ?? node.item).displayLabel}</item-node-label>
          <DisplayMenuView options={vm.options} display={display} onChange={vm.setDisplay} />
        </item-node-label-row>
        <Reasons reasons={Object.values(reasons ?? {}).flat()} />
        {item && !deleted && (
          <WaysView
            ways={ways}
            itemType={node.item.itemType}
            onLink={(name) => onStartLink(name, vm.linkedIds(name))}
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
                <Button variant="ghost-secondary" icon="plus" onClick={() => onStartLink(name, vm.linkedIds(name))}>
                  Link {name}
                </Button>
              </draft-node-link>
            ))}
          </item-node-fields>
        )}
        {item ? (
          <ItemDetails
            item={vm.shownItem}
            display={vm.shownDisplay}
            pullOutLinked={(linked) => onPullOut(linked, null)}
            linkEdit={{
              type,
              changes: linkChanges,
              deletes,
              editing,
              onValue: (link, name, property, value, original) => onEditLink(vm.linkOf(link, name), property, value, original),
              onRemove: (link, name) => onRemoveLink(vm.linkOf(link, name)),
              onRestore: onRestoreLink,
            }}
          />
        ) : (
          <p className="search-node-none">{vm.error ?? 'Loading…'}</p>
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
