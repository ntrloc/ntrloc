/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef, useState } from 'react'
import Button from '../../controls/button/Button'
import { fetchBinaryTypePerspectives } from '../../global/delegate/SchemaDelegate'
import { useItemTypeModel } from '../../global/model/ItemTypeModel'
import { useUserSchemaModel } from '../../global/model/UserSchemaModel'
import { useWorkspace } from '../../global/viewmodel/useWorkspace'
import { guardActingForChange } from '../../global/viewmodel/actingFor'
import SearchPaneControlsView from '../search/searchpane/SearchPaneControlsView'
import SearchPaneResultsView from '../search/searchpane/SearchPaneResultsView'
import { useSearchPaneViewModel } from '../search/searchpane/SearchPaneViewModel'
import BinaryInspector from './BinaryInspector'
import BinaryLinkInspector from './BinaryLinkInspector'
import ChooseExistingDialog from './ChooseExistingDialog'
import GuidancePanel from './GuidancePanel'
import InventoryCanvas from './InventoryCanvas'
import InventoryInspector from './InventoryInspector'
import LinkInspector from './LinkInspector'
import LinkTypeDialog from './LinkTypeDialog'
import NewItemDialog from './NewItemDialog'
import NewItemInspector from './NewItemInspector'
import { useInventoryViewModel } from './InventoryViewModel'
import './InventoryView.css'

// An experiment: search on the left, drag results onto the canvas in the middle, and click a node to
// see and edit its item in the inspector on the right, which collapses out of the way. New items and
// links between nodes wait on the canvas until Save sends them all in one request.
const READ_ONLY = "Items can't be changed in a sandbox."

// Each binary type's binary links, by type name, fetched as its first node comes onto the canvas.
function useBinaryPerspectives(nodes) {
  const [perspectives, setPerspectives] = useState({})
  const requested = useRef(new Set())
  const typesKey = [...new Set(nodes.filter((n) => n.kind === 'binary').map((n) => n.binary.binaryType))].join('|')
  useEffect(() => {
    const unrequested = typesKey.split('|').filter((type) => type && !requested.current.has(type))
    for (const type of unrequested) {
      requested.current.add(type)
      fetchBinaryTypePerspectives(type)
        .then((found) => setPerspectives((current) => ({ ...current, [type]: found })))
        .catch(() => requested.current.delete(type))
    }
  }, [typesKey])
  return perspectives
}

function saveLabel(canvas) {
  if (canvas.saving) return 'Saving…'
  if (canvas.uploading) return 'Uploading…'
  return `Save (${canvas.pendingCount})`
}

function InventoryView() {
  const { searchStatus, results, runSearch, pageable } = useSearchPaneViewModel()
  const canvas = useInventoryViewModel()
  const { getLinkOptions, getLinkEnds } = useUserSchemaModel()
  const { getBinaryLinks } = useItemTypeModel()
  const binaryPerspectives = useBinaryPerspectives(canvas.nodes)
  // Items can't be written in a sandbox yet (docs/ntrloc-changesets-plan.md Phase 5): it shows them, read
  // through the sandbox, but makes and links nothing.
  const { inSandbox } = useWorkspace()
  const [inspectorOpen, setInspectorOpen] = useState(true)
  const [choosingType, setChoosingType] = useState(false)
  // Two nodes being linked, while asking which link: { from, to, options }.
  const [choosingLink, setChoosingLink] = useState(null)
  const [notice, setNotice] = useState(null)
  // Choosing an existing item to link, as guidance offered: { from, link, itemType, categories }.
  const [choosingExisting, setChoosingExisting] = useState(null)

  const nodeById = (id) => canvas.nodes.find((n) => n.id === id)

  function select(kind, id) {
    canvas.select(kind, id)
    if (id) setInspectorOpen(true)
  }

  function linkNodes(fromId, toId) {
    if (inSandbox) {
      setNotice(READ_ONLY)
      return
    }
    const from = nodeById(fromId)
    const to = nodeById(toId)
    if (from.kind === 'binary' || to.kind === 'binary') {
      setNotice("Binaries can't be linked here yet.")
      return
    }
    const options = getLinkOptions(from.itemType, to.itemType)
    setNotice(null)
    if (options.length === 0) setNotice(`No link joins a ${from.itemType} to a ${to.itemType}.`)
    else if (options.length === 1) addLink(fromId, toId, options[0])
    else setChoosingLink({ from, to, options })
  }

  // What a node's expand menu offers, each { id, name, target, kind }: an item's links, as its type's user schema has
  // them, then its binary links; a binary's binary links, then the items holding it (`linkedItems`), for a binary an
  // item can hold -- one not made from another.
  function perspectivesOf(node) {
    if (node.kind === 'binary') {
      const own = (binaryPerspectives[node.binary.binaryType] ?? []).map((p) => ({
        id: `binary:${p.name}`,
        name: p.name,
        target: { name: p.target },
        kind: 'binaries',
      }))
      const held = node.binary.provenance?.madeFrom
        ? []
        : [{ id: 'linkedItems', name: 'linkedItems', target: { name: 'items' }, kind: 'linkedItems' }]
      return [...own, ...held]
    }
    const binaryLinks = getBinaryLinks(node.itemType).map((l) => ({
      id: `binaryLink:${l.name}`,
      name: l.name,
      target: { name: l.accepts ?? 'binaries' },
      kind: 'binaryLink',
    }))
    return [...getLinkEnds(node.itemType), ...binaryLinks]
  }

  function expandBy(node, perspective) {
    if (perspective.kind === 'binaryLink') return canvas.expandBinaryLink(node, perspective.name)
    if (perspective.kind === 'binaries') return canvas.expandBinaries(node, perspective.name)
    if (perspective.kind === 'linkedItems') return canvas.expandLinkedItems(node)
    return canvas.expand(node, perspective)
  }

  async function expand(node, perspective) {
    setNotice(null)
    try {
      const count = await expandBy(node, perspective)
      if (count === 0) setNotice(`${node.displayLabel} has no ${perspective.name}.`)
    } catch (e) {
      setNotice(e.message)
    }
  }

  // Before acting for someone else (or as yourself again): what's on the canvas was seen by whoever it
  // was, so it goes -- after asking, if there are changes not saved.
  function beforeActingForChanges() {
    if (canvas.pendingCount > 0 && !window.confirm('Discard the changes not saved yet?')) return false
    canvas.clearAll()
    setNotice(null)
  }

  // Everything off the canvas -- after asking, if there are changes not saved, which go with it.
  function clearCanvas() {
    if (canvas.pendingCount > 0 && !window.confirm('Clear the canvas? The changes not saved yet are discarded.')) return
    canvas.clearAll()
    setNotice(null)
  }

  // Asked by the user menu before it impersonates someone else, or stops.
  useEffect(() => guardActingForChange(beforeActingForChanges))

  function addLink(fromId, toId, option) {
    canvas.addLink(fromId, toId, option)
    setInspectorOpen(true)
  }

  const { selectedNode, selectedLink, selectedBinaryLink } = canvas
  let title = 'Inspector'
  if (selectedNode?.kind === 'binary') title = `Binary: ${selectedNode.displayLabel}`
  else if (selectedNode) title = `${selectedNode.itemType}: ${selectedNode.displayLabel}`
  else if (selectedLink) title = `Link: ${selectedLink.fromName}`
  else if (selectedBinaryLink) title = `Binary link: ${selectedBinaryLink.fromName}`
  let selection = null
  if (selectedNode) selection = { kind: 'node', id: selectedNode.id }
  else if (selectedLink) selection = { kind: 'link', id: selectedLink.id }
  else if (selectedBinaryLink) selection = { kind: 'binaryLink', id: selectedBinaryLink.id }

  return (
    <inventory-view>
      <inventory-search>
        <SearchPaneControlsView onSearch={runSearch} />
        <SearchPaneResultsView searchStatus={searchStatus} results={results} pageable={pageable} draggable />
      </inventory-search>
      <InventoryCanvas
        nodes={canvas.nodes}
        links={canvas.links.map((l) => (canvas.isChanged(l) ? { ...l, changed: true } : l))}
        binaryLinks={canvas.binaryLinks}
        selection={selection}
        onDropItem={canvas.dropItem}
        onMoveNode={canvas.moveNode}
        onImageError={canvas.dropImage}
        onSelect={select}
        onLinkNodes={linkNodes}
        perspectivesOf={perspectivesOf}
        onExpand={(node, perspective) => void expand(node, perspective)}
        toolbar={
          inSandbox ? (
            <>
              <span className="inventory-read-only">{READ_ONLY}</span>
              <Button variant="ghost-secondary" disabled={canvas.nodes.length === 0 || canvas.saving} onClick={clearCanvas}>
                Clear
              </Button>
            </>
          ) : (
            <>
              <Button variant="secondary" icon="plus" onClick={() => setChoosingType(true)}>
                New item
              </Button>
              <Button
                disabled={canvas.pendingCount === 0 || canvas.saving || canvas.uploading}
                onClick={() => void canvas.save()}
              >
                {saveLabel(canvas)}
              </Button>
              <Button
                variant="ghost-secondary"
                disabled={canvas.pendingCount === 0 || canvas.saving}
                onClick={canvas.discardAll}
              >
                Discard
              </Button>
              <Button variant="ghost-secondary" disabled={canvas.nodes.length === 0 || canvas.saving} onClick={clearCanvas}>
                Clear
              </Button>
            </>
          )
        }
        footer={
          <GuidancePanel
            guidance={canvas.guidance}
            nodes={canvas.nodes}
            onSelect={(id) => select('node', id)}
            onSetValue={canvas.setNodeDraft}
            onCreateLinked={(from, link, itemType) => {
              canvas.addNewLinked(from.itemId, link, itemType)
              setInspectorOpen(true)
            }}
            onChooseExisting={(from, link, way) =>
              setChoosingExisting({ from, link, itemType: way.itemType, categories: way.filter?.categories ?? null })
            }
          />
        }
        banner={
          (canvas.errors || notice) && (
            <inventory-canvas-banner role="alert">
              {notice && <div>{notice}</div>}
              {canvas.errors?.map((e) => (
                <div key={`${e.subject ?? ''}|${e.message}`}>
                  {e.subject && <strong>{e.subject}: </strong>}
                  {e.message}
                </div>
              ))}
            </inventory-canvas-banner>
          )
        }
      />
      {choosingType && (
        <NewItemDialog
          onCancel={() => setChoosingType(false)}
          onCreate={(itemType) => {
            setChoosingType(false)
            canvas.addNewNode(itemType)
            setInspectorOpen(true)
          }}
        />
      )}
      {choosingExisting && (
        <ChooseExistingDialog
          itemType={choosingExisting.itemType}
          categories={choosingExisting.categories}
          onCancel={() => setChoosingExisting(null)}
          onChoose={(item) => {
            canvas.addExistingLinked(choosingExisting.from.itemId, choosingExisting.link, item)
            setChoosingExisting(null)
          }}
        />
      )}
      {choosingLink && (
        <LinkTypeDialog
          from={choosingLink.from}
          to={choosingLink.to}
          options={choosingLink.options}
          onCancel={() => setChoosingLink(null)}
          onChoose={(option) => {
            addLink(choosingLink.from.itemId, choosingLink.to.itemId, option)
            setChoosingLink(null)
          }}
        />
      )}
      <inventory-inspector data-open={inspectorOpen || undefined}>
        <inventory-inspector-header>
          {inspectorOpen && <span className="inventory-inspector-title">{title}</span>}
          <button
            type="button"
            className="inventory-inspector-toggle"
            title={inspectorOpen ? 'Collapse the inspector' : 'Expand the inspector'}
            aria-expanded={inspectorOpen}
            onClick={() => setInspectorOpen((open) => !open)}
          >
            {inspectorOpen ? '»' : '«'}
          </button>
        </inventory-inspector-header>
        {inspectorOpen && <InspectorBody canvas={canvas} nodeById={nodeById} />}
      </inventory-inspector>
    </inventory-view>
  )
}

// What the inspector shows for the selection: a new item's form, an existing item, a binary, a link, or a binary link.
function InspectorBody({ canvas, nodeById }) {
  const { selectedNode, selectedLink, selectedBinaryLink } = canvas
  if (selectedNode?.kind === 'binary') return <BinaryInspector key={selectedNode.id} node={selectedNode} />
  if (selectedBinaryLink) {
    return (
      <BinaryLinkInspector
        key={selectedBinaryLink.id}
        link={selectedBinaryLink}
        from={nodeById(selectedBinaryLink.from)}
        to={nodeById(selectedBinaryLink.to)}
      />
    )
  }
  if (selectedNode?.isNew) {
    return (
      <NewItemInspector
        key={selectedNode.itemId}
        node={selectedNode}
        onChange={canvas.setNodeDraft}
        onAddBinary={canvas.addNodeBinary}
        onBinaryChange={canvas.setNodeBinaryDraft}
        onRemoveBinary={canvas.removeNodeBinary}
        onRemove={canvas.removeNode}
      />
    )
  }
  if (selectedNode) {
    return (
      <InventoryInspector
        key={selectedNode.itemId}
        node={selectedNode}
        onRelabel={canvas.relabelNode}
        onDeleted={canvas.removeNode}
      />
    )
  }
  if (selectedLink) {
    return (
      <LinkInspector
        key={selectedLink.id}
        link={selectedLink}
        from={nodeById(selectedLink.from)}
        to={nodeById(selectedLink.to)}
        changed={canvas.isChanged(selectedLink)}
        onChange={canvas.setLinkDraft}
        onTarget={canvas.setLinkTarget}
        onRemove={canvas.removeLink}
      />
    )
  }
  return <p className="inventory-inspector-message">Click an item, a binary or a link on the canvas to see it here.</p>
}

export default InventoryView
