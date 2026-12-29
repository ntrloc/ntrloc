/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import ItemPanePropertyGroupsEditView from './ItemPanePropertyGroupsEditView'
import PropertyTree from './PropertyTree'
import { buildDraft, mergeEditableGroups } from './ItemPaneViewModel'
import { binaryLinkRights, formatSize, newAddedKey } from './ItemPaneBinariesModel'
import { fetchAttachableBinaries } from '../searchpane/SearchDelegate'
import { flattenProperties } from '../flattenProperties'
import { controlledListDisplayValue } from '../../../global/model/ControlledListValue'

const isImage = (mimeType) => Boolean(mimeType?.startsWith('image/')) && mimeType !== 'image/tiff'

function linkLimits(link) {
  const accepts = link.accepts ?? 'any binary'
  return link.max == null ? accepts : `${accepts}, at most ${link.max}`
}

/** A binary: a thumbnail for an image, and its type and size. */
function BinarySummary({ binary }) {
  return (
    <span className="item-pane-binary-summary">
      {isImage(binary?.mimeType) && <img className="item-pane-binary-thumbnail" src={binary.url} alt="" />}
      <span className="item-pane-binary-text">
        <span className="item-pane-binary-detail">
          {binary?.mimeType || binary?.binaryType || 'file'}
          {binary?.length != null && ` · ${formatSize(binary.length)}`}
        </span>
      </span>
    </span>
  )
}

function PropertyList({ properties }) {
  return flattenProperties(properties ?? {}).map(([path, value]) => (
    <div key={path} className="item-pane-property">
      <span className="item-pane-property-name">{path}</span>
      <span className="item-pane-property-value">
        {Array.isArray(value) ? value.map((v) => controlledListDisplayValue(v)).join(', ') : String(controlledListDisplayValue(value))}
      </span>
    </div>
  ))
}

/**
 * A held binary's own properties (those its binary type declares, then the groups extraction filled, as found) and its
 * link's, each under a heading when it has any.
 */
function HeldProperties({ binary, linkProperties }) {
  const own = Object.keys(binary.properties ?? {}).length > 0
  const link = Object.keys(linkProperties ?? {}).length > 0
  return (
    <>
      {own && (
        <div className="item-pane-binary-properties" data-binary-properties>
          <span className="item-pane-binary-detail">Binary</span>
          <PropertyTree properties={binary.properties} />
        </div>
      )}
      {link && (
        <div className="item-pane-binary-properties" data-link-properties>
          <span className="item-pane-binary-detail">Link</span>
          <PropertyList properties={linkProperties} />
        </div>
      )}
    </>
  )
}

/**
 * Binaries already stored that the reader could attach through `link` (EntityReadService.attachableBinaries): those
 * items hold where the reader may see them, and their own uploads, of the type the link accepts, newest first. Picking
 * one calls onPick(binary); those the item already holds through the link (`heldIds`) aren't offered.
 */
function StoredBinaryPicker({ itemType, link, heldIds, onPick }) {
  const [found, setFound] = useState(null)
  useEffect(() => {
    let current = true
    fetchAttachableBinaries({ itemTypeName: itemType, binaryLink: link.name, limit: 20 })
      .then((result) => current && setFound(result))
      .catch(() => current && setFound({ binaries: [], more: false, failed: true }))
    return () => {
      current = false
    }
  }, [itemType, link.name])
  const offered = (found?.binaries ?? []).filter((b) => !heldIds.has(b.binaryId))
  return (
    <PopoverButton icon="plus" summary="Choose a stored binary">
      {({ close }) => (
        <span className="item-pane-binary-picker">
          {found == null && <span className="item-pane-binary-detail">Loading…</span>}
          {found?.failed && <span className="item-pane-binary-detail">Couldn't load stored binaries.</span>}
          {found && !found.failed && offered.length === 0 && <span className="item-pane-binary-detail">None to choose from.</span>}
          {offered.map((binary) => (
            <button
              key={binary.binaryId}
              type="button"
              className="item-pane-binary-picker-option"
              onClick={() => {
                onPick(binary)
                close()
              }}
            >
              <BinarySummary binary={binary} />
            </button>
          ))}
          {found?.more && (
            <span className="item-pane-binary-detail">Showing the latest {found.binaries.length}.</span>
          )}
        </span>
      )}
    </PopoverButton>
  )
}

// The Binaries tab: each binary link of the item's type (`binaryLinks`, from the schema), with what the item holds
// through it. While editing, `binaryDraft` and onChange(nextDraft) hold the changes, as far as the reader's rights on
// each link go (binaryLinkRights); `groupsOf(link)` gives its property groups, editable where those rights say.
function ItemPaneBinaries({ item, binaryLinks, editing, binaryDraft, onChange, groupsOf }) {
  if (binaryLinks.length === 0) return <div className="item-pane-empty">No binary links.</div>

  const setHeld = (linkId, change) =>
    onChange({ ...binaryDraft, held: { ...binaryDraft.held, [linkId]: { ...binaryDraft.held[linkId], ...change } } })
  const setAdded = (key, change) =>
    onChange({ ...binaryDraft, added: binaryDraft.added.map((a) => (a.key === key ? { ...a, ...change } : a)) })
  const add = (link, what) =>
    onChange({
      ...binaryDraft,
      added: [...binaryDraft.added, { key: newAddedKey(), link, ...what, draft: buildDraft(mergeEditableGroups(groupsOf(link), {})) }],
    })
  const drop = (key) => onChange({ ...binaryDraft, added: binaryDraft.added.filter((a) => a.key !== key) })

  return (
    <>
      {binaryLinks.map((link) => {
        const rights = binaryLinkRights(item, link)
        const held = item.binaries?.[link.name] ?? []
        const added = editing ? binaryDraft.added.filter((a) => a.link.name === link.name) : []
        const kept = held.filter((h) => !(editing && binaryDraft.held[h.link.linkId]?.removed)).length + added.length
        const full = link.max != null && kept >= link.max
        const groups = groupsOf(link)
        const editsProperties = rights.properties.length > 0
        const heldIds = new Set([
          ...held.map((h) => h.binaryId),
          ...added.filter((a) => a.existing).map((a) => a.existing.binaryId),
        ])
        return (
          <div key={link.name} className="item-pane-link-group" data-binary-link={link.name}>
            <span className="item-pane-link-perspective">
              {link.name} <span className="item-pane-binary-detail">({linkLimits(link)})</span>
            </span>
            {held.length === 0 && added.length === 0 && <div className="item-pane-link-target item-pane-binary-detail">None</div>}
            {held.map((holding) => {
              const change = binaryDraft.held[holding.link.linkId]
              const removed = editing && change?.removed
              return (
                <div key={holding.link.linkId} className="item-pane-link-target" data-removed={removed || undefined}>
                  <span className="item-pane-binary-row">
                    <BinarySummary binary={holding} />
                    {editing && rights.detach && (
                      <IconButton
                        icon={removed ? 'undo' : 'trash'}
                        label={removed ? 'Keep this binary' : 'Detach this binary'}
                        variant="secondary"
                        onClick={() => setHeld(holding.link.linkId, { removed: !removed })}
                      />
                    )}
                  </span>
                  {editing && !removed && change && editsProperties ? (
                    <>
                      <HeldProperties binary={holding} />
                      <ItemPanePropertyGroupsEditView
                        groups={mergeEditableGroups(groups, holding.link.properties)}
                        draft={change.draft}
                        onChange={(key, value) => setHeld(holding.link.linkId, { draft: { ...change.draft, [key]: value } })}
                      />
                    </>
                  ) : (
                    <HeldProperties binary={holding} linkProperties={holding.link.properties} />
                  )}
                </div>
              )
            })}
            {added.map((a) => (
              <div key={a.key} className="item-pane-link-target">
                <span className="item-pane-binary-row">
                  {a.file ? (
                    <span className="item-pane-binary-text">
                      <span className="item-pane-link-target-label">{a.file.name}</span>
                      <span className="item-pane-binary-detail">
                        {a.file.type || 'file'} · {formatSize(a.file.size)}, uploaded when saved
                      </span>
                    </span>
                  ) : (
                    <BinarySummary binary={a.existing} />
                  )}
                  <IconButton
                    icon="trash"
                    label={`Don't attach ${a.file?.name ?? 'this binary'}`}
                    variant="secondary"
                    onClick={() => drop(a.key)}
                  />
                </span>
                {editsProperties && (
                  <ItemPanePropertyGroupsEditView
                    groups={mergeEditableGroups(groups, {})}
                    draft={a.draft}
                    onChange={(key, value) => setAdded(a.key, { draft: { ...a.draft, [key]: value } })}
                  />
                )}
              </div>
            ))}
            {editing && rights.attach && !full && (
              <span className="item-pane-link-target item-pane-binary-attach">
                <label className="item-pane-binary-upload">
                  <span>Attach a file</span>
                  <input
                    type="file"
                    aria-label={`Attach a file to ${link.name}`}
                    onChange={(e) => {
                      const file = e.target.files?.[0]
                      if (file) add(link, { file })
                      e.target.value = ''
                    }}
                  />
                </label>
                <StoredBinaryPicker
                  itemType={item.itemType}
                  link={link}
                  heldIds={heldIds}
                  onPick={(existing) => add(link, { existing })}
                />
              </span>
            )}
          </div>
        )
      })}
    </>
  )
}

export default ItemPaneBinaries
