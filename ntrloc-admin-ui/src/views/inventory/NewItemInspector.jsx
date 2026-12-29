/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { useUserSchemaModel } from '../../global/model/UserSchemaModel'
import { formatSize } from '../search/itempane/ItemPaneBinariesModel'
import ItemPanePropertyGroupsEditView from '../search/itempane/ItemPanePropertyGroupsEditView'
import { mergeEditableGroups } from '../search/itempane/ItemPaneViewModel'
import '../search/itempane/ItemPaneView.css'

function limits(link) {
  const accepts = link.accepts ?? 'any binary'
  const count = [link.min > 0 && `at least ${link.min}`, link.max != null && `at most ${link.max}`].filter(Boolean).join(', ')
  return count ? `${accepts}, ${count}` : accepts
}

function uploadState(binary) {
  if (binary.failed) return binary.failed
  return binary.binaryId ? 'uploaded' : 'uploading…'
}

/**
 * The files a new item is to hold, through each binary link it may be given binaries through when created (the create
 * schema): each uploaded as it's chosen, with its link's properties to fill in.
 */
function NewItemBinaries({ node, onAdd, onChange, onRemove }) {
  const { getCreateBinaryLinks } = useUserSchemaModel()
  const binaryLinks = getCreateBinaryLinks(node.itemType)
  if (binaryLinks.length === 0) return null
  return (
    <div className="inventory-new-binaries">
      {binaryLinks.map((link) => {
        const chosen = (node.binaries ?? []).filter((b) => b.link === link.name)
        const full = link.max != null && chosen.length >= link.max
        return (
          <div key={link.name} className="item-pane-link-group" data-binary-link={link.name}>
            <span className="item-pane-link-perspective">
              {link.name} <span className="item-pane-binary-detail">({limits(link)})</span>
            </span>
            {chosen.length === 0 && <div className="item-pane-link-target item-pane-binary-detail">None</div>}
            {chosen.map((b) => (
              <div key={b.key} className="item-pane-link-target">
                <span className="item-pane-binary-row">
                  <span className="item-pane-binary-text">
                    <span className="item-pane-link-target-label">{b.file.name}</span>
                    <span className="item-pane-binary-detail" data-failed={b.failed ? true : undefined}>
                      {b.file.type || 'file'} · {formatSize(b.file.size)}, {uploadState(b)}
                    </span>
                  </span>
                  <IconButton
                    icon="trash"
                    label={`Don't attach ${b.file.name}`}
                    variant="secondary"
                    onClick={() => onRemove(node.itemId, b.key)}
                  />
                </span>
                {link.groups.length > 0 && (
                  <ItemPanePropertyGroupsEditView
                    groups={mergeEditableGroups(link.groups, {})}
                    draft={b.draft}
                    onChange={(key, value) => onChange(node.itemId, b.key, key, value)}
                  />
                )}
              </div>
            ))}
            {!full && (
              <span className="item-pane-link-target item-pane-binary-attach">
                <label className="item-pane-binary-upload">
                  <span>Attach a file</span>
                  <input
                    type="file"
                    aria-label={`Attach a file to ${link.name}`}
                    onChange={(e) => {
                      const file = e.target.files?.[0]
                      if (file) onAdd(node.itemId, link.name, file)
                      e.target.value = ''
                    }}
                  />
                </label>
              </span>
            )}
          </div>
        )
      })}
    </div>
  )
}

// The properties of an item not created yet, to fill in, and the files it's to hold; they're kept with its node
// (onChange, onAddBinary, onBinaryChange, onRemoveBinary), and sent with everything else waiting when the canvas is
// saved. Remove drops the item, and the links drawn to it.
function NewItemInspector({ node, onChange, onAddBinary, onBinaryChange, onRemoveBinary, onRemove }) {
  // Only what may be set when creating.
  const { getCreatePropertyGroups } = useUserSchemaModel()

  return (
    <item-pane-view>
      <p className="inventory-inspector-note">Not created yet: saved with the canvas.</p>
      <ItemPanePropertyGroupsEditView
        groups={getCreatePropertyGroups(node.itemType)}
        draft={node.draft}
        onChange={(key, value) => onChange(node.itemId, key, value)}
      />
      <NewItemBinaries node={node} onAdd={onAddBinary} onChange={onBinaryChange} onRemove={onRemoveBinary} />
      <item-pane-actions>
        <div className="item-pane-actions-left">
          <button type="button" className="item-pane-action-btn" onClick={() => onRemove(node.itemId)}>
            <span aria-hidden="true">✕</span> Remove
          </button>
        </div>
      </item-pane-actions>
    </item-pane-view>
  )
}

export default NewItemInspector
