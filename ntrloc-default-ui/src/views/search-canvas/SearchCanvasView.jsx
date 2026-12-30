/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import { useRef } from 'react'
import { refOf } from './changeRequest'
import DraftNodeView from './DraftNodeView'
import GroupNodeView from './GroupNodeView'
import ItemNodeView from './ItemNodeView'
import LinkLinesView from './LinkLinesView'
import PendingLinksView from './PendingLinksView'
import SearchNodeView from './SearchNodeView'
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
function SearchCanvasView() {
  const canvasRef = useRef(null)
  const vm = useSearchCanvasViewModel(canvasRef)
  const { schema, nodes, view, change, reasons } = vm

  return (
    <search-canvas-view>
      <search-canvas-toolbar>
        <Button icon="plus" className="search-canvas-new" onClick={() => vm.addNode('search')} disabled={!schema}>
          New search
        </Button>
        <Button variant="secondary" icon="plus" onClick={() => vm.addNode('draft')} disabled={!schema || !vm.createSchema}>
          New item
        </Button>
        {vm.error && <span className="search-canvas-error">{vm.error}</span>}
        {change.linking ? (
          <span className="search-canvas-linking">Click a lit item to link it as {change.linking.name} · Escape to cancel</span>
        ) : (
          <span className="search-canvas-hint">Scroll to pan (over the selected search: to scroll its results) · Ctrl/⌘+scroll to zoom · drag the background to pan · drag a result out onto the canvas to keep it · ✎ on an item edits it · maximize a search to give it the whole view</span>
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
      <search-canvas-surface
        ref={canvasRef}
        onPointerDown={vm.startPan}
        onPointerDownCapture={vm.pressWhileLinking}
        onPointerMove={vm.movePointer}
        data-linking={change.linking ? '' : undefined}
        onDragOver={vm.dragOver}
        onDrop={vm.drop}
        onDragEnd={vm.endPull}
      >
        <search-canvas-world style={{ transform: `scale(${view.zoom}) translate(${-view.x}px, ${-view.y}px)` }}>
          <LinkLinesView
            lines={vm.lines}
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
                  onAddFiles={(name, files) => vm.addDraftFiles(node.id, name, files)}
                  onRemoveFile={(name, key) => vm.removeDraftFile(node.id, name, key)}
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
                zoom={view.zoom}
                pending={change.edits[node.item.itemId]}
                linkState={vm.linkStateOf(node)}
                onEdit={(name, value, original) => change.edit(node.item, name, value, original)}
                onStartLink={(name, linkedIds) => change.startLink(node, name, linkedIds)}
                reasons={reasons[node.item.itemId]}
                ways={vm.ways[node.item.itemId]}
                linkChanges={change.linkChanges}
                deletes={change.deletes}
                onDelete={() => change.deleteItem(node.item)}
                onKeep={() => change.keepItem(node.item.itemId)}
                onToggleEdit={() => vm.toggleEditing(node.id)}
                onEditLink={change.editLink}
                onRemoveLink={change.removeExistingLink}
                onRestoreLink={change.restoreLink}
                onPullOut={vm.pullOut}
                onExpand={(item, display) => vm.expand(node.id, item, display)}
                onCollapse={() => vm.collapse(node.id)}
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
        {nodes.length === 0 && schema && <p className="search-canvas-empty">Start with + New search, or + New item.</p>}
      </search-canvas-surface>
    </search-canvas-view>
  )
}

export default SearchCanvasView
