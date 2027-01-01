/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Select from '@ntrloc/ui-controls/select/Select'
import { useState } from 'react'
import DisplayMenuView from './DisplayMenuView'
import { dragNode } from './dragNode'
import { PropertyFields, Reasons } from './FieldView'
import { useFolds } from './ExplodeButtonsView'
import { useItemNodeViewModel } from './ItemNodeViewModel'
import { ItemDetails } from './ResultTileView'
import { startResize } from './tileLayout'
import { useTypeStyle } from './typeColor'
import { useReportedSize } from './useReportedSize'
import { Lagging } from './ItemFactsView'
import { WaysView } from './WaysView'

const MIN_SIZE = { width: 220, height: 120 }

/**
 * One item on the canvas: its type as the title bar, its label beside its own Display menu, then what it shows (a
 * snapshot, loaded again after a save). Each link, or all of them, can be expanded: its linked items (and binaries) nodes of
 * their own, joined to it by lines; one can be dragged out alone. It
 * sizes to what it shows until resized by its grip. In edit mode (node.editing, the canvas's) its properties are fields
 * and its links' boxes edit or remove them; what's changed joins the pending change (pending: its changed values;
 * linkChanges: its links', by linkId) and is marked until saved or discarded. Deleted (deletes), it's marked until saved
 * or kept. binaries: the pending change's binaries and what to do with them (BinarySections, by itemId); onPreview(binary):
 * a held binary clicked. reasons and ways: what the pending change needs of it, and the server's ways out. linkState:
 * while a link is being made, 'target' or 'dim'. readOnly: in a sandbox, where nothing about it can be changed.
 */
function ItemNodeView({ node, outLinks, ownedLinks, schema, zoom, selected, pending, linkState, onMove, onFocus, onClose, onPullOut, onExpand, onCollapse, onEdit, onStartLink, reasons, ways, linkChanges, deletes, binaries, onPreview, onPullOutBinary, isAdmin, readOnly, onDelete, onKeep, onToggleEdit, onEditLink, onRemoveLink, onRestoreLink, onSize }) {
  const vm = useItemNodeViewModel(node, schema, pending, deletes)
  const { type, item, display, editing, deleted } = vm
  const ref = useReportedSize(onSize)
  const [size, setSize] = useState(null)
  const folds = useFolds()
  const typeStyle = useTypeStyle()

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
      data-loading={vm.loading ? '' : undefined}
      data-target={linkState === 'target' ? '' : undefined}
      data-dim={linkState === 'dim' ? '' : undefined}
    >
      <canvas-node-header data-item-type="" style={typeStyle(node.item.itemType)} onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>{node.item.itemType}</span>
        <canvas-node-buttons>
          {!readOnly && (
            <IconButton icon={editing ? 'check' : 'edit'} label={editing ? 'Done editing' : 'Edit'} onClick={onToggleEdit} disabled={!vm.loaded || deleted} />
          )}
          {!readOnly &&
            (deleted ? (
              <IconButton icon="restore" label="Keep this item" onClick={onKeep} />
            ) : (
              <IconButton icon="trash" label="Delete this item" onClick={onDelete} />
            ))}
          <IconButton icon="x" label="Close item" onClick={onClose} />
        </canvas-node-buttons>
      </canvas-node-header>
      <item-node-body>
        <item-node-label-row>
          <item-node-label>{(item ?? node.item).displayLabel}</item-node-label>
          <DisplayMenuView options={vm.options} display={display} onChange={vm.chooseDisplay} />
        </item-node-label-row>
        <Reasons reasons={Object.values(reasons ?? {}).flat()} />
        <Lagging lines={vm.lagging} />
        {vm.error && <p className="change-reason">{vm.error}</p>}
        {vm.missing && <p className="item-node-missing">Not in this workspace.</p>}
        {vm.loaded && !deleted && !readOnly && (
          <WaysView
            ways={ways}
            itemType={node.item.itemType}
            onLink={(name) => vm.startLink(name, onStartLink)}
            onDelete={onDelete}
          />
        )}
        {vm.loaded && editing && !readOnly && (
          <item-node-fields>
            {vm.targets.length > 0 && (
              <item-node-target>
                <span>Edit</span>
                <Select value={vm.target} onChange={(e) => vm.chooseTarget(Number(e.target.value))} aria-label="Revision to edit towards">
                  {vm.targets.map((t) => (
                    <option key={t.revision} value={t.revision}>
                      {t.label}
                    </option>
                  ))}
                </Select>
              </item-node-target>
            )}
            <PropertyFields
              tree={vm.tree}
              valueAt={vm.fieldValue}
              changedAt={(path) => Boolean(pending && path in pending.values)}
              onChange={(path, v, property) => onEdit(path, v, vm.ownValue(path), property)}
            />
            {Object.keys(type?.links ?? {}).map((name) => (
              <draft-node-link key={name}>
                <Button variant="ghost-secondary" icon="plus" onClick={() => vm.startLink(name, onStartLink)}>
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
            pullOutLinked={(linked, link, name) => onPullOut(linked, null, link && { parentId: node.id, owner: item, link, name, chosen: vm.shownDisplay.links[name] })}
            outLinks={outLinks}
            explode={{ onExpand: (only) => onExpand(item, display, only), onCollapse, owned: ownedLinks, folds }}
            linkEdit={{
              type,
              changes: linkChanges,
              deletes,
              editing,
              onValue: (link, name, property, value, original) => onEditLink(vm.linkOf(link, name), property, value, original),
              onRemove: (link, name) => onRemoveLink(vm.linkOf(link, name)),
              onRestore: onRestoreLink,
            }}
            binaryEdit={{
              type,
              editing: editing && vm.loaded,
              rights: item.edit?.binaryLinks,
              adds: binaries.adds[node.item.itemId]?.links,
              changes: binaries.changes,
              onValue: (name, h, property, value, original) => binaries.edit(vm.heldOf(name, h), property, value, original),
              onDetach: (name, h) => binaries.detach(vm.heldOf(name, h)),
              onKeep: binaries.keep,
              onAdd: (name, adds) => binaries.add(node.item, name, adds),
              onRemoveAdd: (name, key) => binaries.removeAdd(node.item.itemId, name, key),
              onAddValue: (name, key, path, value) => binaries.setAddValue(node.item.itemId, name, key, path, value),
            }}
            onPreview={onPreview}
            onPullOutBinary={onPullOutBinary}
            sections={vm.sections}
            facts={{ isAdmin, recalculation: vm.recalculation, onRecalculate: vm.recalculate }}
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
