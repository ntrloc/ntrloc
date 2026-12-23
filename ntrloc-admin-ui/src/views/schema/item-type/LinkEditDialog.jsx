/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '../../../controls/button/Button'
import Dialog from '../../../controls/dialog/Dialog'
import Input from '../../../controls/input/Input'
import Switch from '../../../controls/switch/Switch'
import ChoiceField from './ChoiceField'
import './PropertyEditDialog.css'
import './LinkEditDialog.css'

const toDraft = (perspective) => ({
  name: perspective.name,
  description: perspective.description,
  min: String(perspective.minCardinality ?? 0),
  max: perspective.maxCardinality == null ? '' : String(perspective.maxCardinality),
  minimumOnCreate: Boolean(perspective.minimumOnCreate),
  maximumGoingForward: Boolean(perspective.maximumGoingForward),
})

const WHOLE_NUMBER = /^\d+$/

// What's wrong with one direction's draft, or null. A blank maximum means any number.
function problem(draft, label) {
  if (draft.name.trim() === '') return `${label} needs a name.`
  if (!WHOLE_NUMBER.test(draft.min.trim())) return `${label}'s minimum must be a whole number.`
  const max = draft.max.trim()
  if (max === '') return null
  if (!WHOLE_NUMBER.test(max) || Number(max) < 1) return `${label}'s maximum must be blank (any) or at least 1.`
  if (Number(max) < Number(draft.min)) return `${label}'s maximum can't be less than its minimum.`
  return null
}

const toValues = (draft) => ({
  name: draft.name.trim(),
  description: draft.description.trim(),
  minCardinality: Number(draft.min.trim()),
  maxCardinality: draft.max.trim() === '' ? null : Number(draft.max.trim()),
  // Going forward only means something for a limit that's there.
  minimumOnCreate: draft.minimumOnCreate && Number(draft.min.trim()) > 0,
  maximumGoingForward: draft.maximumGoingForward && draft.max.trim() !== '',
})

// A minimum on create binds only items created from now on; a maximum going forward only stops links being added, so
// items already over it keep theirs (docs/ntrloc-schema-evolution-plan.md decision 20). Each opens a transition.
function DirectionFields({ heading, draft, onChange, autoFocus }) {
  const set = (key) => (e) => onChange({ ...draft, [key]: e.target.value })
  const toggle = (key) => (on) => onChange({ ...draft, [key]: on })
  const hasMin = WHOLE_NUMBER.test(draft.min.trim()) && Number(draft.min.trim()) > 0
  const hasMax = draft.max.trim() !== ''
  return (
    <section className="link-edit-direction">
      <h3>{heading.charAt(0).toUpperCase() + heading.slice(1)}</h3>
      <property-edit-fields>
        <Input name="Name" autoFocus={autoFocus} value={draft.name} onChange={set('name')} />
        <Input name="Description" value={draft.description} onChange={set('description')} />
        <Input name="Minimum" inputMode="numeric" value={draft.min} onChange={set('min')} />
        <Input name="Maximum" inputMode="numeric" placeholder="Any" value={draft.max} onChange={set('max')} />
        {hasMin && (
          <Switch name="Minimum for new items only" on={draft.minimumOnCreate} onChange={toggle('minimumOnCreate')} />
        )}
        {hasMax && (
          <Switch name="Maximum stops new links only" on={draft.maximumGoingForward} onChange={toggle('maximumGoingForward')} />
        )}
      </property-edit-fields>
    </section>
  )
}

// Creates a link (`isNew`) or edits one: its two directions, this item type's own (`forward`) and
// the target's way back (`reverse`, absent for a symmetric link), each with its name, description,
// and how many items it allows. A new link from this item type to itself (`sourceId`) can be made
// symmetric: both sides call it the same, so it has the one direction, shared -- chosen now, for good. Only a new link's target -- an item type or a trait -- can be
// chosen, from `targetOptions`; `targetName` names the target with a given id. Properties are added once the link is in the
// list, not here. As with PropertyEditDialog, Apply only hands the values back to the item type's
// pending edits, and waits until everything is valid. Problems show once something has been
// changed, not as soon as the dialog opens.
function LinkEditDialog({ isNew = false, sourceName, sourceId, symmetric: initiallySymmetric = false, targetOptions, targetId, targetName, forward, reverse, onApply, onCancel }) {
  const [target, setTarget] = useState(targetId)
  const [forwardDraft, setForwardDraft] = useState(() => toDraft(forward))
  const [reverseDraft, setReverseDraft] = useState(() => reverse && toDraft(reverse))
  const [symmetric, setSymmetric] = useState(initiallySymmetric)
  // Only a link to this item type itself can be symmetric.
  const canBeSymmetric = isNew && target != null && target === sourceId
  const oneWay = !reverseDraft || (canBeSymmetric && symmetric)
  const [touched, setTouched] = useState(false)
  const touch = (setter) => (value) => {
    setTouched(true)
    setter(value)
  }

  const error =
    (isNew && !target ? 'Choose what this links to.' : null) ??
    problem(forwardDraft, 'This link') ??
    (!oneWay && problem(reverseDraft, 'The way back'))
  const shownTarget = isNew && !target ? 'the target' : targetName(target)

  return (
    <Dialog
      title={isNew && !forward.name ? 'New item link' : `Edit item link ${forward.name}`}
      onCancel={onCancel}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onCancel}>
            Cancel
          </Button>
          <Button
            variant="secondary"
            disabled={Boolean(error)}
            onClick={() => onApply(toValues(forwardDraft), oneWay ? null : toValues(reverseDraft), target)}
          >
            Apply
          </Button>
        </>
      }
    >
      <link-edit-fields>
        {isNew ? (
          <ChoiceField
            name="Links to"
            options={targetOptions}
            value={target}
            onChange={touch(setTarget)}
            placeholder="Choose an item type or trait"
          />
        ) : (
          <Input name="Links to" editable={false} value={shownTarget} />
        )}
        {canBeSymmetric && (
          <Switch name="Both sides call it the same (symmetric)" on={symmetric} onChange={touch(setSymmetric)} />
        )}
        <DirectionFields
          heading={oneWay ? `${sourceName} and ${shownTarget}, both ways` : `${sourceName} to ${shownTarget}`}
          draft={forwardDraft}
          onChange={touch(setForwardDraft)}
          autoFocus
        />
        {!oneWay && (
          <DirectionFields heading={`${shownTarget} back to ${sourceName}`} draft={reverseDraft} onChange={touch(setReverseDraft)} />
        )}
      </link-edit-fields>
      {error && touched && <p className="property-edit-error">{error}</p>}
    </Dialog>
  )
}

export default LinkEditDialog
