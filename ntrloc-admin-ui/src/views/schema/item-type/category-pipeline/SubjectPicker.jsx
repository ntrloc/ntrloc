/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import FieldLabel from '../../../../controls/field-label/FieldLabel'
import OptionList from '../../../../controls/option-list/OptionList'
import PopoverButton from '../../../../controls/popover-button/PopoverButton'
import { findItemType, linkPropertiesOf, linksOf, propertiesOf, stateMachinesOf } from './pipelineSchema'
import { subjectFromSteps, subjectSteps } from './pipelineDraft'
import './SubjectPicker.css'

const ITSELF = 'itself'

/**
 * What a condition reads: a chain of dropdowns from the pipeline's item type, each choosing the next step (the item, a
 * property, a linked item, a link, a state). Offers only what the evaluator reads; outside a counting condition, only
 * links to one item. subject: a Context, or null for the item. start: { kind: 'item', itemTypeId } or { kind: 'link',
 * link }.
 */
function SubjectPicker({ name = 'Subject', schema, itemTypeId, start = null, subject, counting, itselfAllowed = true, onChange }) {
  const steps = subjectSteps(subject)
  // What each row stands on: the start, then each item or link a step reaches.
  const rows = [start ?? { kind: 'item', itemTypeId }]
  for (const step of steps) {
    const at = rows.at(-1)
    if (step.type === 'STEP_TO_LINK' && at.kind === 'item') {
      rows.push({ kind: 'link', link: linksOf(schema, at.itemTypeId).find((l) => l.id === step.linkPerspectiveId) ?? null })
    } else if (step.type === 'STEP_TO_ITEM') {
      const target = at.kind === 'link' ? at.link?.targetItemTypeId : linksOf(schema, at.itemTypeId).find((l) => l.id === step.linkPerspectiveId)?.targetItemTypeId
      rows.push({ kind: 'item', itemTypeId: target ?? null })
    } else break
  }

  function choose(row, value) {
    const kept = steps.slice(0, row)
    if (value === ITSELF) return onChange(kept.length === 0 ? null : subjectFromSteps(kept))
    const [kind, id] = value.split(':')
    const at = rows[row]
    const linkOf = () => linksOf(schema, at.itemTypeId).find((l) => l.id === id)
    let step
    if (kind === 'property') step = { type: 'STEP_TO_PROPERTY', propertyId: id }
    else if (kind === 'state') step = { type: 'STEP_TO_STATE_MACHINE', stateMachineId: id }
    else if (kind === 'linkstep') step = { type: 'STEP_TO_LINK', linkPerspectiveId: id, each: linkOf()?.toMany ?? false }
    // Through this link to its far item.
    else if (kind === 'far') step = { type: 'STEP_TO_ITEM', linkPerspectiveId: at.link.id, each: false }
    else step = { type: 'STEP_TO_ITEM', linkPerspectiveId: id, each: linkOf()?.toMany ?? false }
    onChange(subjectFromSteps([...kept, step]))
  }

  return (
    <subject-picker>
      <FieldLabel>{name}</FieldLabel>
      {rows.map((at, row) => {
        const all = at.kind === 'link' ? linkOptions(schema, at.link) : optionsFor(schema, at.itemTypeId, counting)
        const options = row === 0 && !itselfAllowed ? all.filter((o) => o.value !== ITSELF) : all
        const step = steps[row]
        const value = step ? valueOf(step, at) : ITSELF
        const usable = at.kind === 'link' ? Boolean(at.link) : Boolean(at.itemTypeId)
        return (
          <subject-picker-row key={steps.slice(0, row).map((s, i) => valueOf(s, rows[i])).join('/') || 'start'}>
            <PopoverButton summary={options.find((o) => o.value === value)?.label ?? (value === ITSELF ? 'Choose…' : 'Unknown')} disabled={!usable}>
              {({ close }) => (
                <OptionList
                  options={options}
                  value={value}
                  onChange={(v) => {
                    choose(row, v)
                    close()
                  }}
                />
              )}
            </PopoverButton>
          </subject-picker-row>
        )
      })}
    </subject-picker>
  )
}

/** at: the row the step is taken from -- on a link, a step to an item goes through that link to its far item. */
function valueOf(step, at) {
  if (step.type === 'STEP_TO_PROPERTY') return `property:${step.propertyId}`
  if (step.type === 'STEP_TO_STATE_MACHINE') return `state:${step.stateMachineId}`
  if (step.type === 'STEP_TO_LINK') return `linkstep:${step.linkPerspectiveId}`
  return at?.kind === 'link' ? 'far:' : `link:${step.linkPerspectiveId}`
}

function optionsFor(schema, itemTypeId, counting) {
  const byName = (a, b) => a.label.localeCompare(b.label)
  const links = linksOf(schema, itemTypeId).filter((l) => l.targetItemTypeId && (counting || !l.toMany))
  return [
    { value: ITSELF, label: `the ${findItemType(schema, itemTypeId)?.name ?? 'item'}` },
    ...propertiesOf(schema, itemTypeId)
      .filter((p) => p.type !== 'OBJECT')
      .map((p) => ({ value: `property:${p.id}`, label: `Property: ${p.name}` }))
      .sort(byName),
    ...links.map((l) => ({ value: `link:${l.id}`, label: `Linked ${l.toMany ? 'items, for each' : 'item'}: ${l.name} (${l.targetName})` })).sort(byName),
    ...links
      .filter((l) => linkPropertiesOf(schema, l.linkId).length > 0)
      .map((l) => ({ value: `linkstep:${l.id}`, label: l.toMany ? `Links, for each: ${l.name} (their properties)` : `Link: ${l.name} (its properties)` }))
      .sort(byName),
    ...stateMachinesOf(schema, itemTypeId)
      .map((m) => ({ value: `state:${m.id}`, label: `State of: ${m.name}` }))
      .sort(byName),
  ]
}

/** On a link: the link itself, one of its own properties, or the item at its far end. */
function linkOptions(schema, link) {
  if (!link) return [{ value: ITSELF, label: 'the link' }]
  return [
    { value: ITSELF, label: `the ${link.name} link` },
    ...linkPropertiesOf(schema, link.linkId)
      .filter((p) => p.type !== 'OBJECT')
      .map((p) => ({ value: `property:${p.id}`, label: `Link property: ${p.name}` }))
      .sort((a, b) => a.label.localeCompare(b.label)),
    { value: 'far:', label: `Its ${link.targetName ?? 'item'}` },
  ]
}

export default SubjectPicker
