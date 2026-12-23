/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '../../controls/button/Button'
import { describe } from './describeRequirement'
import './GuidancePanel.css'

// PROTOTYPE: guided assembly (docs/ntrloc-conformance-discussion-notes.md §50). What the changes on the
// canvas still need before they can be saved, as the server says (/api/mutation/validate): each
// requirement put as something to do, on the item it's about, with buttons for the ways the server offers
// (link an existing item, create one, set a value), then any warnings: an item the user won't see once it's
// saved, with what would keep it in sight. `guidance` is { ready, requirements, problems, warnings }.
//
// Requirements name items as the request does: `$<refId>` for a new item on the canvas (its node id),
// `$new` for one a way would create, an id for an existing item.
function GuidancePanel({ guidance, nodes, onSelect, onSetValue, onCreateLinked, onChooseExisting }) {
  if (!guidance) return null
  const nodeOf = (ref) => nodes.find((n) => n.itemId === (ref?.startsWith('$') ? ref.slice(1) : ref))
  const label = (subject) =>
    subject.item === '$new' ? `a new ${subject.itemType}` : (nodeOf(subject.item)?.displayLabel ?? subject.itemType)

  const requirements = guidance.requirements ?? []
  const problems = guidance.problems ?? []
  const warnings = guidance.warnings ?? []
  const actions = { nodeOf, onSelect, onSetValue, onCreateLinked, onChooseExisting }
  return (
    <inventory-guidance data-ready={guidance.ready || undefined}>
      {guidance.ready ? (
        <p className="inventory-guidance-ready">Ready to save.</p>
      ) : (
        <>
          <p className="inventory-guidance-title">To finish</p>
          <ul>
            {requirements.map((r) => (
              <RequirementItem
                key={`${r.subject.item}|${r.subject.link ?? ''}|${r.subject.property ?? ''}|${r.predicate.type}`}
                requirement={r}
                label={label}
                actions={actions}
              />
            ))}
            {problems.map((p) => (
              <li key={`${p.path}|${p.message}`} className="inventory-guidance-problem">
                {p.message}
              </li>
            ))}
          </ul>
        </>
      )}
      {warnings.length > 0 && (
        <ul className="inventory-guidance-warnings">
          {warnings.map((w) => (
            <WarningItem key={w.subject.item} warning={w} label={label} actions={actions} />
          ))}
        </ul>
      )}
    </inventory-guidance>
  )
}

function RequirementItem({ requirement, label, actions }) {
  const { subject, because = [], ways = [] } = requirement
  const node = actions.nodeOf(subject.item)
  return (
    <li>
      <button type="button" className="inventory-guidance-subject" onClick={() => node && actions.onSelect(node.itemId)}>
        {label(subject)}
      </button>
      : {describe(requirement)}
      <SetValueButton requirement={requirement} node={node} onSetValue={actions.onSetValue} />
      {ways.length > 0 && (
        <ul className="inventory-guidance-ways">
          {ways.map((way, i) => (
            <WayItem key={`${way.kind}|${way.itemType ?? ''}|${i}`} way={way} requirement={requirement} label={label} actions={actions} />
          ))}
        </ul>
      )}
      {because.length > 0 && (
        <ul className="inventory-guidance-because">
          {because.map((b) => (
            <li key={b}>{b}</li>
          ))}
        </ul>
      )}
    </li>
  )
}

// An item the user won't see once it's saved, why, and the values that would keep it in sight.
function WarningItem({ warning, label, actions }) {
  const { subject, because = [], ways = [] } = warning
  const node = actions.nodeOf(subject.item)
  const steps = ways.flatMap((way) => way.steps ?? [])
  return (
    <li>
      <button type="button" className="inventory-guidance-subject" onClick={() => node && actions.onSelect(node.itemId)}>
        {label(subject)}
      </button>
      : {node && !node.isNew ? 'this change takes it out of your sight' : "you won't see it once it's saved"}
      {steps.length > 0 && (
        <ul className="inventory-guidance-ways">
          <li>
            To keep it in sight: {ways.map((way) => (way.steps ?? []).map((s) => describe(s)).join('; ')).join(', or ')}
            {steps.map((s) => (
              <SetValueButton key={`${s.subject.property}|${s.predicate.type}`} requirement={s} node={node} onSetValue={actions.onSetValue} />
            ))}
          </li>
        </ul>
      )}
      {because.length > 0 && (
        <ul className="inventory-guidance-because">
          {because.map((b) => (
            <li key={b}>{b}</li>
          ))}
        </ul>
      )}
    </li>
  )
}

// One way to meet a requirement: a button where the canvas can do it, otherwise words.
function WayItem({ way, requirement, label, actions }) {
  const { subject } = requirement
  const node = actions.nodeOf(subject.item)
  const steps = way.steps ?? []
  switch (way.kind) {
    case 'EXISTING':
      return (
        <li>
          <Button className="inventory-guidance-btn" variant="secondary" onClick={() => actions.onChooseExisting(node, subject.link, way)}>
            Choose an existing {way.itemType}
            {way.filter?.categories && ` in ${way.filter.categories.join(' or ')}`}…
          </Button>
        </li>
      )
    case 'NEW':
      return (
        <li>
          <Button className="inventory-guidance-btn" variant="secondary" onClick={() => actions.onCreateLinked(node, subject.link, way.itemType)}>
            Create a new {way.itemType}
          </Button>
          {steps.length > 0 && <span className="inventory-guidance-then"> then {steps.map((s) => describe(s)).join('; ')}</span>}
        </li>
      )
    case 'STEPS':
      return (
        <li>
          {way.role && <span>With role '{way.role}': </span>}
          {steps.map((s) => `${label(s.subject)}: ${describe(s)}`).join('; ')}
        </li>
      )
    case 'UNLINK':
      return <li>or take the link away</li>
    case 'DELETE':
      return <li>or delete it too</li>
    default:
      return null
  }
}

// "Set owner to Trade", for each value the server names on a new item on the canvas.
function SetValueButton({ requirement, node, onSetValue }) {
  const { subject, predicate } = requirement
  if (!node?.isNew || !subject.property || subject.link) return null
  let values = []
  if (predicate.type === 'STRING_EQUALS') values = [predicate.value]
  else if (predicate.type === 'ONE_OF') values = [...predicate.values]
  return values.map((value) => (
    <Button
      key={String(value)}
      className="inventory-guidance-btn"
      variant="ghost-secondary"
      onClick={() => onSetValue(node.itemId, subject.property, value)}
    >
      Set {subject.property} to {String(value)}
    </Button>
  ))
}

export default GuidancePanel
