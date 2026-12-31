/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { fileLabel, sizeLabel } from './binaryModel'
import { useBinaryNodeViewModel } from './BinaryNodeViewModel'
import { BinaryTile } from './BinaryTileView'
import { dragNode } from './dragNode'
import { ValueRows } from './ResultTileView'
import { typeColor } from './typeColor'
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
 * its properties, the binaries linked to it (each previewed, or dragged out as a binary node of its own), and the items
 * holding it (each dragged out onto the canvas as an item node). Expanded, the items holding it are nodes of their own,
 * joined to it by lines.
 */
function BinaryNodeView({ node, schema, selected, onMove, onFocus, onClose, onPreview, onPullOut, onPullOutBinary, onExpand, onCollapse, onSize }) {
  const ref = useReportedSize(onSize)
  const vm = useBinaryNodeViewModel(node, schema)
  const { binary } = node
  return (
    <binary-node ref={ref} data-tile-id={node.id} style={{ left: node.x, top: node.y, zIndex: node.z }} onPointerDown={onFocus} data-selected={selected ? '' : undefined}>
      <canvas-node-header data-item-type="" style={{ background: typeColor(binary.binaryType ?? 'binary') }} onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>{binary.binaryType ?? 'Binary'}</span>
        <canvas-node-buttons>
          <IconButton
            icon={node.expanded ? 'collapse' : 'expand'}
            label={node.expanded ? 'Collapse the items holding it' : 'Expand the items holding it'}
            onClick={() => (node.expanded ? onCollapse() : onExpand(vm.holders))}
            disabled={!node.expanded && vm.holders.length === 0}
          />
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
        {vm.linked.map(({ name, links }) => (
          <binary-node-section key={name} role="group" aria-label={name}>
            <span className="result-row-name">{name}</span>
            <binary-tiles>
              {links.map((l) => (
                <binary-held key={l.linkId}>
                  <binary-tile
                    role="button"
                    tabIndex={0}
                    aria-label={`Preview ${name}: ${fileLabel(l.binary)}`}
                    onClick={() => onPreview(l.binary, name, vm.pathVia(name))}
                    draggable="true"
                    onDragStart={(e) => {
                      e.stopPropagation()
                      e.dataTransfer.setData('application/x-ntrloc-binary', l.binary.binaryId)
                      e.dataTransfer.effectAllowed = 'copy'
                      onPullOutBinary(l.binary, vm.pathVia(name))
                    }}
                  >
                    <BinaryTile binary={l.binary} label={name} />
                  </binary-tile>
                </binary-held>
              ))}
            </binary-tiles>
          </binary-node-section>
        ))}
        <binary-node-section role="group" aria-label="held by">
          <span className="result-row-name">held by {vm.total > 0 ? `(${vm.total})` : ''}</span>
          {vm.error && <p className="change-reason">{vm.error}</p>}
          <linked-tiles>
            {vm.holders.map((h) => (
              <linked-link key={h.linkId}>
                <link-box>
                  <span className="link-box-value">{h.binaryLink}</span>
                </link-box>
                <linked-tile
                  draggable="true"
                  onDragStart={(e) => {
                    e.stopPropagation()
                    e.dataTransfer.setData('application/x-ntrloc-item', h.itemId)
                    e.dataTransfer.effectAllowed = 'copy'
                    onPullOut({ itemId: h.itemId, itemType: h.itemType, displayLabel: h.displayLabel })
                  }}
                >
                  <result-tile-type style={{ background: typeColor(h.itemType) }}>{h.itemType}</result-tile-type>
                  <linked-tile-body>
                    <span className="linked-tile-label">{h.displayLabel}</span>
                  </linked-tile-body>
                </linked-tile>
              </linked-link>
            ))}
          </linked-tiles>
          {!vm.error && vm.total === 0 && <span className="binary-slot-hint">No item you can see holds it.</span>}
          {vm.more && (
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
