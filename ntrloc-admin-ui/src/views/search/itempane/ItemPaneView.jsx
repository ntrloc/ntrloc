/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { gapPhrase, standingPhrase } from './conformancePhrases'
import Select from '../../../controls/select/Select'
import PaneView from '../PaneView'
import ItemPanePropertyGroupsView from './ItemPanePropertyGroupsView'
import ItemPanePropertyGroupsEditView from './ItemPanePropertyGroupsEditView'
import TabView from '../../../controls/tabview/TabView'
import ModalPopupView from '../../../controls/modal/ModalPopupView'
import { flattenProperties } from '../flattenProperties'
import { deleteItems, recalculateCategories, sendMutation, uploadBinary, validateMutation } from '../searchpane/SearchDelegate'
import { describe } from '../../inventory/describeRequirement'
import { fetchMe } from '../../../global/delegate/AccountDelegate'
import { controlledListDisplayValue } from '../../../global/model/ControlledListValue'
import {
  useItemPaneViewModel,
  buildDraft,
  buildPropertyDiff,
  editableGroupsFor,
  editTargets,
} from './ItemPaneViewModel'
import ItemPaneBinaries from './ItemPaneBinaries'
import {
  binaryDraftOf,
  binaryLinkGroups,
  binaryLinkMutations,
  binaryLinkRights,
  hasBinaryChanges,
  mayEditBinaries,
} from './ItemPaneBinariesModel'
import { useItemTypeModel } from '../../../global/model/ItemTypeModel'
import './ItemPaneView.css'

// What deleting asks, naming the items that can't be without this one and go with it.
function deleteQuestion(label, alsoDelete) {
  if (alsoDelete.length === 0) return `Delete "${label}"? This can't be undone.`
  const names = alsoDelete.map((d) => '"' + d.label + '"').join(', ')
  const pronoun = alsoDelete.length === 1 ? 'it' : 'they'
  return `Delete "${label}"? ${names} can't be without it, so ${pronoun} will be deleted too. This can't be undone.`
}

function ItemPaneView({ itemTypeName, itemId, onClose, onItemDeleted, maximized, onToggleMaximize }) {
  const { status, item, groupedProperties, reload, writable } = useItemPaneViewModel(itemTypeName, itemId)
  // "Photo: IMG_0988.JPG" -- the item type used to be shown as its own line in the content area;
  // folding it into the header leaves the content area free for just the tabs (see
  // ItemPaneContent) and matches how SearchResultItemView already pairs type + label.
  const title = item ? `${item.itemType}: ${item.displayLabel}` : itemTypeName

  return (
    <PaneView title={title} onClose={onClose} maximized={maximized} onToggleMaximize={onToggleMaximize}>
      {status === 'loading' && <item-pane-view>Loading…</item-pane-view>}
      {status === 'notFound' && <item-pane-view>Item not found.</item-pane-view>}
      {status === 'error' && <item-pane-view>Failed to load item.</item-pane-view>}
      {status === 'ready' && item && (
        <ItemPaneContent
          item={item}
          groupedProperties={groupedProperties}
          onItemDeleted={onItemDeleted}
          onSaved={reload}
          writable={writable}
        />
      )}
    </PaneView>
  )
}

// An item's actions, save errors and tabs, without the pane around them -- the Inventory inspector shows it too, without
// the Binaries tab (`showBinaries`): there its binaries are nodes on the canvas.
export function ItemPaneContent({ item, groupedProperties, onItemDeleted, onSaved, writable, showBinaries = true }) {
  // The first binary the item holds that a browser can show, through any of its binary links.
  const previewable = Object.values(item.binaries ?? {})
    .flat()
    .find((binary) => binary?.url && isPreviewableMimeType(binary.mimeType))
  const canPreview = Boolean(previewable)

  const [confirmingDelete, setConfirmingDelete] = useState(false)
  const [editing, setEditing] = useState(false)
  const [draft, setDraft] = useState({})
  // The revision an edit aims at (null: the item's own); its form takes that revision's definitions.
  const [target, setTarget] = useState(null)
  const targets = editTargets(item.edit)
  const editableGroups = editableGroupsFor(item, target)
  const [saving, setSaving] = useState(false)
  const [saveErrors, setSaveErrors] = useState(null)
  // The item type's binary links, and what an edit changes on them (ItemPaneBinaries).
  const { getBinaryLinks, getEditableBinaryLinkPropertyGroups } = useItemTypeModel()
  const binaryLinks = showBinaries ? getBinaryLinks(item.itemType) : []
  // A binary link's property groups, editable where the reader's rights on this item say.
  const binaryGroupsOf = (link) => binaryLinkGroups(getEditableBinaryLinkPropertyGroups(link.linkId), binaryLinkRights(item, link))
  const [binaryDraft, setBinaryDraft] = useState({ held: {}, added: [] })
  // Matches sections' own first-entry rule below (Preview first when present) -- a lazy initializer
  // since canPreview is already known by the time this mounts, not something to react to afterward.
  const [activeTabKey, setActiveTabKey] = useState(() => (canPreview ? 'preview' : 'properties'))
  const linkEntries = Object.entries(item.links ?? {})
  const stateEntries = Object.entries(item.states ?? {})

  // Checked (after a pause) whenever the edit changes: what saving it would mean for the user's sight of the
  // item (docs/ntrloc-roles-plan.md E.2). An answer to an older edit is dropped.
  const [checked, setChecked] = useState(null)
  // A chosen file isn't checked (it has no id until it's uploaded), so it's left out here.
  const diffKey = editing ? JSON.stringify(buildPropertyDiff(editableGroups, draft)) : null
  useEffect(() => {
    if (!diffKey || diffKey === '{}') return undefined
    let current = true
    const timer = setTimeout(() => {
      validateMutation({ items: [{ type: 'UPDATE', itemId: item.itemId, properties: JSON.parse(diffKey) }], itemLinks: [] })
        .then((result) => current && setChecked({ key: diffKey, warnings: result.warnings ?? [], requirements: result.requirements ?? [] }))
        .catch(() => {})
    }, 250)
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [diffKey, item.itemId])
  const warnings = checked?.key === diffKey ? checked.warnings : []
  const needs = checked?.key === diffKey ? checked.requirements : []

  // Whether deleting it would go through, checked when it's shown (docs/ntrloc-roles-plan.md E.3): as is, or
  // along with the items that need it (where the user may delete them), or not at all.
  const [deleteCheck, setDeleteCheck] = useState(null)
  const mayDelete = writable && Boolean(item.edit?.delete)
  useEffect(() => {
    if (!mayDelete) return undefined
    let current = true
    validateMutation({ items: [{ type: 'DELETE', itemId: item.itemId }], itemLinks: [] })
      .then((result) => current && setDeleteCheck({ item, result }))
      .catch(() => {})
    return () => {
      current = false
    }
  }, [mayDelete, item])
  const deletion = deletionPlan(deleteCheck?.item === item ? deleteCheck.result : null, item)

  async function handleConfirmDelete() {
    setConfirmingDelete(false)
    const ids = [item.itemId, ...deletion.alsoDelete.map((d) => d.itemId)]
    await deleteItems(ids)
    ids.forEach((id) => onItemDeleted?.(id))
  }

  function handleTargetChange(revision) {
    const next = revision === item.edit.revision ? null : revision
    setTarget(next)
    setDraft(buildDraft(editableGroupsFor(item, next)))
  }

  function handleEditClick() {
    setTarget(null)
    setDraft(buildDraft(editableGroupsFor(item, null)))
    setBinaryDraft(binaryDraftOf(item, binaryLinks, binaryGroupsOf))
    setSaveErrors(null)
    setEditing(true)
    // Straight to what just became editable -- the item's properties, or else its binaries -- rather than staying on
    // Linked items or Categories.
    setActiveTabKey(mayEdit(item.edit) || !showBinaries || !mayEditBinaries(item.edit) ? 'properties' : 'binaries')
  }

  function handleCancelClick() {
    setEditing(false)
    setDraft({})
    setBinaryDraft({ held: {}, added: [] })
    setSaveErrors(null)
  }

  function handleFieldChange(key, value) {
    setDraft((current) => ({ ...current, [key]: value }))
  }

  async function handleSaveClick() {
    const diff = buildPropertyDiff(editableGroups, draft)
    const binariesChanged = hasBinaryChanges(item, binaryLinks, binaryDraft, binaryGroupsOf)
    if (Object.keys(diff).length === 0 && !binariesChanged) {
      setEditing(false)
      return
    }
    setSaving(true)
    setSaveErrors(null)
    let result
    try {
      // The item's own changes and its binary links' go out as one request; files are uploaded first, for their ids.
      const binaryLinkChanges = binariesChanged
        ? await binaryLinkMutations(item, binaryLinks, binaryDraft, binaryGroupsOf, uploadBinary)
        : []
      result = await sendMutation({
        items: Object.keys(diff).length > 0 ? [{ type: 'UPDATE', itemId: item.itemId, properties: diff }] : [],
        itemLinks: [],
        binaryLinks: binaryLinkChanges,
      })
    } catch (e) {
      result = { ok: false, errors: [{ path: '', message: e.message }] }
    }
    setSaving(false)
    if (result.ok) {
      setEditing(false)
      onSaved?.()
    } else {
      setSaveErrors(result.errors)
    }
  }

  // Properties/Links/States/Categories used to be always-visible, independently collapsible/plain
  // sections; a tab view reads better now that each has real content worth its own screen space --
  // only one needs to be visible at a time. States is omitted for an item in no state machine (the
  // user schema doesn't say which types have them). Preview is the same kind of omission, and -- unlike every other tab -- goes
  // first when present, since it's the thing most worth seeing immediately for a file whose content
  // a browser can actually render. Properties itself is the flattened dot-path/grid layout
  // (ItemPanePropertyGroupsView) rather than PropertyTreeView's indented tree -- an item-pane-only
  // experiment for now; search results still use the indented tree. While editing, that tab swaps to
  // ItemPanePropertyGroupsEditView, fed editableGroups (schema-driven -- every property the type
  // defines, not just the ones groupedProperties' data-only walk happens to find set) instead.
  const sections = [
    ...(canPreview ? [{ key: 'preview', label: 'Preview', view: <ItemPanePreview url={previewable.url} />, padding: 0 }] : []),
    {
      key: 'properties',
      label: 'Properties',
      view: editing ? (
        <>
          {targets.length > 0 && (
            <EditTarget targets={targets} own={item.edit.revision} value={target ?? item.edit.revision} onChange={handleTargetChange} />
          )}
          <ItemPanePropertyGroupsEditView groups={editableGroups} draft={draft} onChange={handleFieldChange} />
        </>
      ) : (
        <ItemPanePropertyGroupsView groups={groupedProperties} />
      ),
    },
    { key: 'links', label: 'Linked items', view: <ItemPaneLinks linkEntries={linkEntries} /> },
    ...(binaryLinks.length > 0
      ? [
          {
            key: 'binaries',
            label: 'Binaries',
            view: (
              <ItemPaneBinaries
                item={item}
                binaryLinks={binaryLinks}
                editing={editing}
                binaryDraft={binaryDraft}
                onChange={setBinaryDraft}
                groupsOf={binaryGroupsOf}
              />
            ),
          },
        ]
      : []),
    ...(stateEntries.length > 0
      ? [{ key: 'states', label: 'States', view: <ItemPaneStates stateEntries={stateEntries} /> }]
      : []),
    { key: 'categories', label: 'Categories', view: <ItemPaneCategories item={item} writable={writable} onRecalculated={onSaved} /> },
  ]

  return (
    <item-pane-view>
      {/* Edit/Save+Cancel and Delete sit in their own fixed left/right slots (not a single flex row
          with space-between) so one appearing without the other -- e.g. a category grants delete but
          not edit -- doesn't pull the remaining button to the wrong side. */}
      <item-pane-actions>
        <div className="item-pane-actions-left">
          {!writable && <span className="item-pane-read-only">Items can't be changed in a sandbox.</span>}
          {writable && !editing && (mayEdit(item.edit) || (showBinaries && mayEditBinaries(item.edit))) && (
            <button type="button" className="item-pane-action-btn" title="Edit" onClick={handleEditClick}>
              <span aria-hidden="true">✎</span> Edit
            </button>
          )}
          {editing && (
            <>
              <button type="button" className="item-pane-action-btn" title="Save" onClick={handleSaveClick} disabled={saving}>
                <span aria-hidden="true">💾</span> Save
              </button>
              <button type="button" className="item-pane-action-btn" title="Cancel" onClick={handleCancelClick} disabled={saving}>
                <span aria-hidden="true">✕</span> Cancel
              </button>
            </>
          )}
        </div>
        <div className="item-pane-actions-right">
          {writable && item.edit?.delete && (
            <button
              type="button"
              className="item-pane-action-btn item-pane-action-delete"
              title="Delete"
              disabled={editing || deletion.blocked !== null}
              onClick={() => setConfirmingDelete(true)}
            >
              <span aria-hidden="true">🗑</span> Delete
            </button>
          )}
        </div>
      </item-pane-actions>

      {deletion.blocked && !editing && <p className="item-pane-delete-blocked">Can&apos;t be deleted: {deletion.blocked}.</p>}

      <ItemPaneConformance conformance={item.conformance} toMeet={item.edit?.toMeet ?? []} />

      {needs.length > 0 && (
        <div className="item-pane-save-warnings">
          {needs.map((r) => (
            <div key={`${r.subject.item}|${r.subject.property ?? r.subject.link ?? ''}|${r.predicate.type}`}>
              Can&apos;t save yet: {describe(r)}
              {r.because?.length > 0 && ` (${r.because.join('; ')})`}.
            </div>
          ))}
        </div>
      )}

      {warnings.length > 0 && (
        <div className="item-pane-save-warnings">
          {warnings.map((w) => (
            <div key={w.subject.item}>
              Saving this takes it out of your sight: {(w.because ?? []).join('; ')}.
            </div>
          ))}
        </div>
      )}

      {saveErrors && (
        <div className="item-pane-save-errors">
          {saveErrors.map((error) => (
            <div key={error.path}>{error.message}</div>
          ))}
        </div>
      )}

      <TabView sections={sections} activeKey={activeTabKey} onActiveKeyChange={setActiveTabKey} borderStyle="top" />

      <ModalPopupView
        open={confirmingDelete}
        message={deleteQuestion(item.displayLabel, deletion.alsoDelete)}
        onConfirm={handleConfirmDelete}
        onCancel={() => setConfirmingDelete(false)}
      />
    </item-pane-view>
  )
}

function ItemPaneLinks({ linkEntries }) {
  if (linkEntries.length === 0) {
    return <div className="item-pane-empty">No linked items.</div>
  }

  return (
    <>
      {linkEntries.map(([perspective, links]) => (
        <div key={perspective} className="item-pane-link-group">
          <span className="item-pane-link-perspective">{perspective}</span>
          {links.map((link) => (
            <div key={link.linkId} className="item-pane-link-target">
              <div className="item-pane-link-target-label">{link.item.displayLabel}</div>
              <ItemPaneLinkConformance conformance={link.conformance} toMeet={link.edit?.toMeet ?? []} />
              {flattenProperties(link.item.properties).map(([path, value]) => (
                <div key={path} className="item-pane-property">
                  <span className="item-pane-property-name">{path}</span>
                  <span className="item-pane-property-value">{formatLinkedPropertyValue(value)}</span>
                </div>
              ))}
            </div>
          ))}
        </div>
      ))}
    </>
  )
}

// A linked item's property can itself be a {value,label} controlled-list leaf, or (SET/LIST) an
// array of them -- flattenProperties never descends into either shape (see its own comment), so
// this is the one place that resolves it down to display text.
function formatLinkedPropertyValue(value) {
  if (Array.isArray(value)) return value.map((v) => controlledListDisplayValue(v)).join(', ')
  return String(controlledListDisplayValue(value))
}

// <img> covers everything a browser can actually render inline this way -- SVG included, since
// browsers rasterize it the same as any other image src. Video/audio aren't image-displayable the
// same way (they'd need their own element and controls, a different preview altogether), so
// they're deliberately not included here even though some are technically "browser-displayable."
function isPreviewableMimeType(mimeType) {
  return typeof mimeType === 'string' && mimeType.startsWith('image/')
}

function editTargetLabel(r, own, latest) {
  if (r === own) return `at revision ${r} (as it is)`
  return r === latest ? `towards revision ${r} (latest)` : `towards revision ${r}`
}

function ItemPanePreview({ url }) {
  return <img className="item-pane-preview-image" src={url} alt="" />
}

// Which revision an edit of an item (or link) behind aims at: as it is, or towards a newer one, whose definitions the form takes.
export function EditTarget({ targets, own, value, onChange }) {
  const latest = targets[targets.length - 1]
  return (
    <label className="item-pane-edit-target">
      Edit
      <Select value={value} onChange={(e) => onChange(Number(e.target.value))}>
        {targets.map((r) => (
          <option key={r} value={r}>
            {editTargetLabel(r, own, latest)}
          </option>
        ))}
      </Select>
    </label>
  )
}

// Whether this reader may change anything on the item: some property in its edit is editable.
function mayEdit(edit) {
  const any = (properties, groups) => properties.some((p) => p.editable) || groups.some((g) => any(g.properties, g.groups))
  return Boolean(edit) && any(edit.properties, edit.groups)
}

// Shown only for an item behind its type's latest revision, or behind on how many links it has
// (docs/ntrloc-schema-evolution-plan.md steps 2.5, 4.6, 5.7): for each newer revision, what it lacks for it (its
// edit's toMeet). An edit that fills those gaps moves it up. No gaps listed: it already meets that revision and is
// moved up shortly, or what it lacks is in properties this reader can't see.
function ItemPaneConformance({ conformance, toMeet }) {
  if (!conformance) return null
  const structureBehind = conformance.revision < conformance.latest
  const perspectives = conformance.perspectives ?? []
  if (!structureBehind && perspectives.length === 0) return null
  return (
    <div className="item-pane-conformance" data-testid="item-pane-conformance">
      {structureBehind && (
        <>
          <div>
            At revision {conformance.revision} of its type; the latest is {conformance.latest}.
          </div>
          <RevisionGaps groups={toMeet.filter((g) => g.axis === 'STRUCTURE')} />
        </>
      )}
      {perspectives.map((p) => {
        const groups = toMeet.filter((g) => g.axis === 'LINK_COUNT' && g.perspective === p.perspective)
        const phrases = groups.map((g) => ({ revision: g.revision, phrase: standingPhrase(g) })).filter((g) => g.phrase)
        return (
          <div key={p.perspective} data-perspective={p.perspective}>
            Its {p.perspective} links are at revision {p.revision} of {p.latest}
            {phrases.length === 1 && groups.length === 1 ? `: ${phrases[0].phrase}.` : '.'}
            {groups.length > 1 && phrases.length > 0 && (
              <ul>
                {phrases.map((g) => (
                  <li key={g.revision}>
                    For revision {g.revision}: {g.phrase}
                  </li>
                ))}
              </ul>
            )}
          </div>
        )
      })}
    </div>
  )
}

// One newer revision's gaps listed as they are; several, each under the revision it's for.
function RevisionGaps({ groups }) {
  const withGaps = groups.filter((g) => g.gaps.length > 0)
  if (withGaps.length === 0) return null
  if (groups.length === 1) return <GapList gaps={withGaps[0].gaps} />
  return (
    <ul>
      {withGaps.map((g) => (
        <li key={g.revision}>
          For revision {g.revision}:
          <GapList gaps={g.gaps} />
        </li>
      ))}
    </ul>
  )
}

function GapList({ gaps }) {
  return (
    <ul>
      {gaps.map((gap) => (
        <li key={`${gap.property}|${gap.kind}|${gap.index ?? ''}`}>{gapPhrase(gap)}</li>
      ))}
    </ul>
  )
}

// A link behind its link type's latest revision (step 4.6) says so under its target, with what it lacks.
export function ItemPaneLinkConformance({ conformance, toMeet }) {
  if (!conformance) return null
  return (
    <div className="item-pane-link-conformance" data-testid="item-pane-link-conformance">
      This link is at revision {conformance.revision} of its type; the latest is {conformance.latest}.
      <RevisionGaps groups={toMeet} />
    </div>
  )
}

function ItemPaneStates({ stateEntries }) {
  if (stateEntries.length === 0) {
    return <div className="item-pane-empty">No states.</div>
  }

  return (
    <>
      {stateEntries.map(([machineName, state]) => (
        <div key={machineName} className="item-pane-state">
          <span className="item-pane-state-machine">{machineName}</span>
          <span className="item-pane-state-value">{state.currentState ?? '—'}</span>
        </div>
      ))}
    </>
  )
}

// The item's categories; for an admin, a way to have its type's pipelines decide them again -- for an item
// last changed before a pipeline existed or changed, which a pipeline otherwise leaves as it was.
// onRecalculated() reloads the item once anything changed. Not in a sandbox (!writable): it would write live's.
function ItemPaneCategories({ item, writable, onRecalculated }) {
  const { categories } = item
  const [isAdmin, setIsAdmin] = useState(false)
  const [note, setNote] = useState(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    fetchMe()
      .then((me) => setIsAdmin(me.isAdmin))
      .catch(() => setIsAdmin(false))
  }, [])

  async function recalculate() {
    setBusy(true)
    try {
      const { added, removed } = await recalculateCategories(item.itemId)
      const changes = [added.length && `added ${added.join(', ')}`, removed.length && `removed ${removed.join(', ')}`]
      setNote(changes.some(Boolean) ? `Recalculated: ${changes.filter(Boolean).join('; ')}.` : 'Recalculated: no change.')
      if (added.length || removed.length) onRecalculated?.()
    } catch (e) {
      setNote(e.message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="item-pane-categories">
      <div className="item-pane-category-list">
        {!categories || categories.length === 0 ? (
          <span className="item-pane-empty">No categories.</span>
        ) : (
          categories.join(', ')
        )}
      </div>
      {isAdmin && writable && (
        <div className="item-pane-categories-recalculate">
          <button type="button" className="item-pane-action-btn" onClick={() => void recalculate()} disabled={busy}>
            {busy ? 'Recalculating…' : 'Recalculate categories'}
          </button>
          {note && <span className="item-pane-empty">{note}</span>}
        </div>
      )}
    </div>
  )
}

export default ItemPaneView

// What deleting the item takes, from the server's check of it: `blocked`, why it can't be (null: it can);
// `alsoDelete`, the items that need it and would go too ({ itemId, label }). Items it links to are named from its
// own links; one the user can't see is a problem, not a requirement.
function deletionPlan(result, item) {
  if (!result || result.ready) return { blocked: null, alsoDelete: [] }
  const labels = new Map(
    Object.values(item.links ?? {})
      .flat()
      .map((l) => [l.item?.itemId, l.item?.displayLabel]),
  )
  const problems = result.problems ?? []
  if (problems.length > 0) return { blocked: problems.map((p) => p.message).join('; '), alsoDelete: [] }
  const requirements = result.requirements ?? []
  const label = (r) => labels.get(r.subject.item) ?? `a ${r.subject.itemType}`
  const stuck = requirements.find((r) => !(r.ways ?? []).some((w) => w.kind === 'DELETE'))
  if (stuck) {
    const other = (stuck.ways ?? []).find((w) => w.kind === 'EXISTING')
    const instead = other ? `; link it to another ${other.itemType} first` : ''
    return {
      blocked: `"${label(stuck)}" needs it through '${stuck.subject.link}'${instead}`,
      alsoDelete: [],
    }
  }
  return { blocked: null, alsoDelete: requirements.map((r) => ({ itemId: r.subject.item, label: label(r) })) }
}

