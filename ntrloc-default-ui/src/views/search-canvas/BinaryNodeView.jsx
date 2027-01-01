/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { fileLabel, sizeLabel } from './binaryModel'
import { useBinaryNodeViewModel } from './BinaryNodeViewModel'
import { BinaryTile } from './BinaryTileView'
import { binaryLineId, HELD_BY, heldLineId, viaOf } from './canvasModel'
import { dragNode } from './dragNode'
import { ExplodeButtons, outness, SectionName, useFolds } from './ExplodeButtonsView'
import { ValueRows } from './ResultTileView'
import { useTypeStyle } from './typeColor'
import { useReportedSize } from './useReportedSize'

function Fact({ name, children }) {
  return (
    <result-row>
      <span className="result-row-name">{name}</span>
      <span className="result-row-value">{children}</span>
    </result-row>
  )
}

/** Who or what made it: a person's upload, or the system's tool (with the binary it was made from). */
function Provenance({ provenance }) {
  if (!provenance) return null
  if (provenance.origin === 'PERSON') return <Fact name="uploaded by">{provenance.uploadedBy?.email ?? 'a person'}</Fact>
  return (
    <>
      <Fact name="made by">{[provenance.tool, provenance.version].filter(Boolean).join(' ')}</Fact>
      {provenance.madeFrom && <Fact name="made from">{provenance.madeFrom}</Fact>}
    </>
  )
}

/**
 * A binary on the canvas, read-only: its content (clicked: shown over the canvas), what it is and where it came from,
 * its properties, the binaries linked to it (each previewed), and the items holding it. Like an item node's links, each
 * of those sections (or all at once) breaks out onto the canvas as nodes joined to it by lines, one can be dragged out
 * alone, what's out is dimmed, and a section folds once all of it is out.
 */
function BinaryNodeView({ node, schema, selected, outLinks, ownedLinks, onMove, onFocus, onClose, onPreview, onPullOut, onPullOutBinary, onExpand, onCollapse, onSize }) {
  const ref = useReportedSize(onSize)
  const vm = useBinaryNodeViewModel(node, schema)
  const folds = useFolds()
  const typeStyle = useTypeStyle()
  const { binary } = node
  const linked = vm.linked.map((l) => ({ ...l, path: vm.pathVia(l.name) }))
  const explode = { owned: ownedLinks }
  const expand = (only) => onExpand(vm.holders, linked, only)
  const allIds = [...linked.flatMap((l) => l.links.map((k) => binaryLineId(k.linkId))), ...vm.holders.map((h) => heldLineId(h.linkId))]
  // what: what its expand and collapse buttons say they act on; the name, unless given.
  const header = (name, via, ids, what = name) => {
    const out = outness(ids, outLinks, explode)
    const folded = folds.folded(via, ids.length > 0 && !out.anyIn)
    return {
      folded,
      row: (
        <result-tile-link-name>
          <SectionName name={name} folded={folded} onToggle={() => folds.toggle(via, ids.length > 0 && !out.anyIn)} />
          {ids.length > 0 && <ExplodeButtons what={what} {...out} onExpand={() => expand(via)} onCollapse={() => onCollapse(via)} />}
        </result-tile-link-name>
      ),
    }
  }
  const heldBy = header(`held by${vm.total > 0 ? ` (${vm.total})` : ''}`, HELD_BY, vm.holders.map((h) => heldLineId(h.linkId)), 'the items holding it')
  return (
    <binary-node ref={ref} data-tile-id={node.id} style={{ left: node.x, top: node.y, zIndex: node.z }} onPointerDown={onFocus} data-selected={selected ? '' : undefined}>
      <canvas-node-header data-item-type="" style={typeStyle(binary.binaryType ?? 'binary')} onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>{binary.binaryType ?? 'Binary'}</span>
        <canvas-node-buttons>
          <IconButton icon="x" label="Close binary" onClick={onClose} />
        </canvas-node-buttons>
      </canvas-node-header>
      <binary-node-body>
        <binary-tile role="button" tabIndex={0} aria-label="Preview" onClick={() => onPreview(binary, binary.binaryType ?? 'binary')}>
          <BinaryTile binary={binary} />
        </binary-tile>
        <result-rows>
          <Fact name="mime type">{binary.mimeType ?? 'unknown'}</Fact>
          <Fact name="size">{sizeLabel(binary.length)}</Fact>
          {binary.createdAt && <Fact name="created">{new Date(binary.createdAt).toLocaleString()}</Fact>}
          <Provenance provenance={binary.provenance} />
          {binary.hash?.sha256 && <Fact name="sha256">{binary.hash.sha256}</Fact>}
        </result-rows>
        {vm.propertyPaths.length > 0 && (
          <binary-node-section>
            <span className="result-row-name">properties</span>
            <ValueRows values={binary.properties} paths={vm.propertyPaths} />
          </binary-node-section>
        )}
        {allIds.length > 0 && (
          <links-header>
            <span className="result-row-name">links</span>
            <ExplodeButtons what="all links" {...outness(allIds, outLinks, explode)} onExpand={() => expand(null)} onCollapse={() => onCollapse(null)} />
          </links-header>
        )}
        {linked.map(({ name, links, path }) => {
          const via = viaOf('binary', name)
          const section = header(name, via, links.map((l) => binaryLineId(l.linkId)))
          return (
            <binary-node-section key={name} role="group" aria-label={name}>
              {section.row}
              {!section.folded && (
                <binary-tiles>
                  {links.map((l) => {
                    const pulledOut = outLinks.has(binaryLineId(l.linkId))
                    return (
                      <binary-held key={l.linkId} data-out={pulledOut ? '' : undefined}>
                        <binary-tile
                          role="button"
                          tabIndex={0}
                          aria-label={`Preview ${name}: ${fileLabel(l.binary)}`}
                          onClick={() => onPreview(l.binary, name, path)}
                          draggable={pulledOut ? undefined : 'true'}
                          onDragStart={(e) => {
                            if (pulledOut) return
                            e.stopPropagation()
                            e.dataTransfer.setData('application/x-ntrloc-binary', l.binary.binaryId)
                            e.dataTransfer.effectAllowed = 'copy'
                            onPullOutBinary(l.binary, path, { binaryNodeId: node.id, name, link: l })
                          }}
                        >
                          <BinaryTile binary={l.binary} label={name} />
                        </binary-tile>
                      </binary-held>
                    )
                  })}
                </binary-tiles>
              )}
            </binary-node-section>
          )
        })}
        <binary-node-section role="group" aria-label="held by">
          {heldBy.row}
          {vm.error && <p className="change-reason">{vm.error}</p>}
          {!heldBy.folded && (
            <linked-tiles>
              {vm.holders.map((h) => {
                const pulledOut = outLinks.has(heldLineId(h.linkId))
                return (
                  <linked-link key={h.linkId} data-out={pulledOut ? '' : undefined}>
                    <link-box>
                      <span className="link-box-value">{h.binaryLink}</span>
                    </link-box>
                    <linked-tile
                      draggable={pulledOut ? undefined : 'true'}
                      onDragStart={(e) => {
                        if (pulledOut) return
                        e.stopPropagation()
                        e.dataTransfer.setData('application/x-ntrloc-item', h.itemId)
                        e.dataTransfer.effectAllowed = 'copy'
                        onPullOut({ itemId: h.itemId, itemType: h.itemType, displayLabel: h.displayLabel }, null, { binaryNodeId: node.id, holder: h })
                      }}
                    >
                      <result-tile-type style={typeStyle(h.itemType)}>{h.itemType}</result-tile-type>
                      <linked-tile-body>
                        <span className="linked-tile-label">{h.displayLabel}</span>
                      </linked-tile-body>
                    </linked-tile>
                  </linked-link>
                )
              })}
            </linked-tiles>
          )}
          {!vm.error && vm.total === 0 && <span className="binary-slot-hint">No item you can see holds it.</span>}
          {vm.more && !heldBy.folded && (
            <Button variant="ghost-secondary" onClick={vm.loadMore}>
              More
            </Button>
          )}
        </binary-node-section>
      </binary-node-body>
    </binary-node>
  )
}

export default BinaryNodeView
