/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import { useRef, useState } from 'react'
import { linksOut, linksOwned } from './canvasModel'
import { refOf } from './changeRequest'
import BinaryNodeView from './BinaryNodeView'
import DraftNodeView from './DraftNodeView'
import GroupNodeView from './GroupNodeView'
import ItemNodeView from './ItemNodeView'
import LinkLinesView from './LinkLinesView'
import PendingLinksView from './PendingLinksView'
import PreviewView from './PreviewView'
import SearchNodeView from './SearchNodeView'
import SettingsView from '../settings/SettingsView'
import { useSearchCanvasViewModel } from './SearchCanvasViewModel'
import './SearchCanvasView.css'

/**
 * An infinite canvas of searches, each a node holding its criteria and, once run, its results. Scrolling pans,
 * Ctrl/Cmd+scroll zooms, dragging the background pans; a node moves by its title bar. Clicking a node selects it, and
 * over the selected node the wheel scrolls its results instead; clicking the background deselects it. A maximized search
 * covers the viewport: the canvas holds still and the wheel scrolls its results, until it's restored. Items are edited
 * where they're shown, new ones are made as draft nodes, and links are made between any of them; all of it is the
 * pending change, marked where it is and saved (or discarded) together from one quiet summary.
 */
/** The path to a binary an item holds through this binary link (fetchLinkedBinaries). */
function heldThrough(item, binaryLink) {
  return { itemId: item.itemId, itemType: item.itemType, binaryLink, hops: [] }
}

function SearchCanvasView() {
  const canvasRef = useRef(null)
  const vm = useSearchCanvasViewModel(canvasRef)
  const { schema, nodes, view, change, reasons } = vm
  // The node under the pointer: its lines' labels show, as the selected node's do.
  const [hoveredId, setHoveredId] = useState(null)
  const [settingsOpen, setSettingsOpen] = useState(false)
  const hover = (e) => {
    const id = e.target.closest?.('[data-tile-id]')?.dataset.tileId
    setHoveredId(id === undefined ? null : Number(id))
  }

  return (
    <search-canvas-view>
      <search-canvas-toolbar>
        <Button icon="plus" className="search-canvas-new" onClick={() => vm.addNode('search')} disabled={!schema}>
          New search
        </Button>
        {!vm.readOnly && (
          <Button variant="secondary" icon="plus" onClick={() => vm.addNode('draft')} disabled={!schema || !vm.createSchema}>
            New item
          </Button>
        )}
        <Button variant="secondary" icon="settings" onClick={() => setSettingsOpen(true)}>
          Settings
        </Button>
        {vm.error && <span className="search-canvas-error">{vm.error}</span>}
        {change.linking && (
          <span className="search-canvas-linking">Click a lit item to link it as {change.linking.name} · Escape to cancel</span>
        )}
        {change.pending && (
          <change-summary>
            {vm.elsewhere.map((reason) => (
              <span key={reason} className="change-reason">
                {reason}
              </span>
            ))}
            {change.problems.map((p) => (
              <span key={`${p.path}:${p.message}`} className="change-reason">
                {p.message}
              </span>
            ))}
            <span>{change.count === 1 ? '1 change' : `${change.count} changes`}</span>
            <Button onClick={change.save} disabled={!change.ready}>
              {change.busy ? 'Saving…' : 'Save'}
            </Button>
            <Button variant="ghost-secondary" onClick={change.discard} disabled={change.busy}>
              Discard
            </Button>
          </change-summary>
        )}
      </search-canvas-toolbar>
      {settingsOpen && <SettingsView schema={schema} onClose={() => setSettingsOpen(false)} />}
      {vm.readOnly && (
        <search-canvas-band role="status">
          In sandbox '{vm.sandboxName}' — items are read here; they can't be changed in a sandbox yet.
        </search-canvas-band>
      )}
      <search-canvas-surface
        ref={canvasRef}
        onPointerDown={vm.startPan}
        onPointerDownCapture={vm.pressWhileLinking}
        onPointerMove={vm.movePointer}
        data-linking={change.linking ? '' : undefined}
        onDragStartCapture={vm.startDrag}
        onDragOver={vm.dragOver}
        onDrop={vm.drop}
        onPointerOver={hover}
        onPointerLeave={() => setHoveredId(null)}
        onDragEnd={vm.endPull}
      >
        <search-canvas-world style={{ transform: `scale(${view.zoom}) translate(${-view.x}px, ${-view.y}px)` }}>
          <LinkLinesView
            lines={vm.lines}
            labelled={new Set([hoveredId, vm.selectedId])}
            boxes={vm.boxes}
            schema={schema}
            editing={vm.editingIds}
            changes={change.linkChanges}
            gone={vm.deletedIds}
            onEdit={change.editLink}
            onRemove={change.removeExistingLink}
            onRestore={change.restoreLink}
          />
          {schema && (
            <PendingLinksView
              schema={schema}
              tiles={nodes}
              links={change.links}
              boxes={vm.boxes}
              linking={change.linking}
              pointer={vm.pointer}
              onValue={change.setLinkValue}
              onRemove={change.removeLink}
            />
          )}
          {nodes.map((node) => {
            const common = {
              node,
              schema,
              selected: node.id === vm.selectedId,
              onMove: (dx, dy) => vm.moveNode(node.id, dx, dy),
              onFocus: () => vm.focus(node.id),
              onClose: () => vm.close(node.id),
              onSize: (size) => vm.reportSize(node.id, size),
            }
            const maximized = node.id === vm.maximizedId
            if (node.kind === 'draft')
              return (
                <DraftNodeView
                  key={node.id}
                  {...common}
                  types={vm.draftTypes}
                  reasons={reasons['$' + refOf(node)]}
                  linkState={vm.linkStateOf(node)}
                  onRemove={() => vm.close(node.id)}
                  onChooseType={(typeName) => vm.chooseDraftType(node.id, typeName)}
                  onValue={(name, value) => vm.setDraftValue(node.id, name, value)}
                  onStartLink={(name) => change.startLink(node, name)}
                  onAddBinaries={(name, adds) => vm.addDraftBinaries(node.id, name, adds)}
                  onRemoveBinary={(name, key) => vm.removeDraftBinary(node.id, name, key)}
                  onBinaryValue={(name, key, path, value) => vm.setDraftBinaryValue(node.id, name, key, path, value)}
                />
              )
            if (node.kind === 'binary')
              return (
                <BinaryNodeView
                  key={node.id}
                  {...common}
                  schema={vm.schema}
                  onPreview={vm.showPreview}
                  outLinks={linksOut(nodes, vm.lines, node.id)}
                  ownedLinks={linksOwned(nodes, vm.lines, node.id)}
                  onPullOut={vm.pullOut}
                  onPullOutBinary={vm.pullOutBinary}
                  onExpand={(holders, linked, only) => vm.expandBinary(node.id, holders, linked, only)}
                  onCollapse={(only) => vm.collapseLinks(node.id, only)}
                />
              )
            if (node.kind === 'group')
              return (
                <GroupNodeView
                  key={node.id}
                  {...common}
                  zoom={view.zoom}
                  onPullOut={vm.pullOut}
                />
              )
            return node.kind === 'item' ? (
              <ItemNodeView
                key={node.id}
                {...common}
                outLinks={linksOut(nodes, vm.lines, node.id)}
                ownedLinks={linksOwned(nodes, vm.lines, node.id)}
                zoom={view.zoom}
                pending={change.edits[node.item.itemId]}
                linkState={vm.linkStateOf(node)}
                onEdit={(name, value, original, definition) => change.edit(node.item, name, value, original, definition)}
                isAdmin={vm.isAdmin}
                readOnly={vm.readOnly}
                onStartLink={(name, linkedIds) => change.startLink(node, name, linkedIds)}
                reasons={reasons[node.item.itemId]}
                ways={vm.ways[node.item.itemId]}
                linkChanges={change.linkChanges}
                deletes={change.deletes}
                binaries={vm.binaries}
                onPreview={(binary, name) => vm.showPreview(binary, `${node.item.displayLabel ?? ''} · ${name}`, heldThrough(node.item, name))}
                onPullOutBinary={(binary, name) => vm.pullOutBinary(binary, heldThrough(node.item, name), { parentId: node.id, name })}
                onDelete={() => change.deleteItem(node.item)}
                onKeep={() => change.keepItem(node.item.itemId)}
                onToggleEdit={() => vm.toggleEditing(node.id)}
                onEditLink={change.editLink}
                onRemoveLink={change.removeExistingLink}
                onRestoreLink={change.restoreLink}
                onPullOut={vm.pullOut}
                onExpand={(item, display, only) => vm.expand(node.id, item, display, only)}
                onCollapse={(only) => vm.collapseLinks(node.id, only)}
              />
            ) : (
              <SearchNodeView
                key={node.id}
                {...common}
                zoom={maximized ? 1 : view.zoom}
                viewport={{ ...view, ...vm.surfaceSize }}
                maximized={maximized}
                onToggleMaximize={() => vm.toggleMaximize(node.id)}
                onPullOut={vm.pullOut}
              />
            )
          })}
        </search-canvas-world>
      </search-canvas-surface>
      {vm.preview && (
        <PreviewView
          binary={vm.preview.binary}
          title={vm.preview.title}
          onClose={vm.closePreview}
          onPlace={vm.preview.path ? () => vm.placeBinary(vm.preview.binary, vm.preview.path) : undefined}
        />
      )}
    </search-canvas-view>
  )
}

export default SearchCanvasView
