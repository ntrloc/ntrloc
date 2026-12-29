/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import CollapsibleCard from '@ntrloc/ui-controls/collapsible-card/CollapsibleCard'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import Input from '@ntrloc/ui-controls/input/Input'
import { KIND_LABELS } from '../../../global/model/RemovalModel'
import { useRemovalDetailViewModel } from './RemovalDetailViewModel'
import '../EntityOverviewList.css'
import '../DefinitionActions.css'
import '../item-type/PropertyEditDialog.css'
import './RemovalDetailView.css'

const when = (at) => new Date(at).toLocaleString()

/**
 * A removal: what was removed, where, when and by whom; what went with it; the element's removals and restores so far;
 * and, where it can come back on its own, Restore.
 */
function RemovalDetailView({ removalId, navigation }) {
  const vm = useRemovalDetailViewModel(removalId, navigation)
  const [collapsed, setCollapsed] = useState(() => new Set())
  const [confirming, setConfirming] = useState(false)
  const { removal } = vm

  if (vm.status !== 'ready') return <p>Loading…</p>
  if (!removal) return <p>Not removed, or restored since.</p>

  const toggle = (key) =>
    setCollapsed((previous) => {
      const next = new Set(previous)
      if (!next.delete(key)) next.add(key)
      return next
    })
  const { element } = removal
  const cards = [
    {
      key: 'overview',
      label: 'Overview',
      view: (
        <dl className="entity-overview-list">
          <Row term="Kind">{KIND_LABELS[element.kind]}</Row>
          {element.parent && <Row term="Where">{element.parent}</Row>}
          <Row term="Removed">
            {when(removal.at)}
            {removal.by && ` by ${removal.by}`}
          </Row>
          <Row term="Schema revision">{removal.schemaRevision}</Row>
          {!removal.restorable && <Row term="Restore">Only with what it was removed with.</Row>}
        </dl>
      ),
    },
    {
      key: 'along',
      label: 'Removed with it',
      view:
        removal.alsoRemoved.length === 0 ? (
          <p className="entity-overview-empty">Nothing else.</p>
        ) : (
          <table className="removal-table">
            <thead>
              <tr>
                <th>Kind</th>
                <th>Name</th>
                <th>Where</th>
              </tr>
            </thead>
            <tbody>
              {removal.alsoRemoved.map((other) => (
                <tr key={other.id}>
                  <td>{KIND_LABELS[other.kind]}</td>
                  <td>{other.name}</td>
                  <td>{other.parent}</td>
                </tr>
              ))}
            </tbody>
          </table>
        ),
    },
    {
      key: 'history',
      label: 'History',
      view: (
        <table className="removal-table">
          <thead>
            <tr>
              <th>What</th>
              <th>When</th>
              <th>By</th>
              <th>Schema revision</th>
            </tr>
          </thead>
          <tbody>
            {removal.history.map((entry) => (
              <tr key={entry.seq}>
                <td>{entry.status === 'REMOVED' ? 'Removed' : 'Restored'}</td>
                <td>{when(entry.at)}</td>
                <td>{entry.actorName}</td>
                <td>{entry.schemaRevision}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ),
    },
  ]

  return (
    <removal-detail-view>
      <removal-detail-header>
        <h2>{element.name}</h2>
        {removal.restorable && (
          <definition-actions>
            <Button variant="ghost-secondary" icon="undo" onClick={() => setConfirming(true)}>
              Restore
            </Button>
          </definition-actions>
        )}
      </removal-detail-header>
      <removal-detail-cards>
        {cards.map((card) => (
          <CollapsibleCard key={card.key} title={card.label} expanded={!collapsed.has(card.key)} onToggle={() => toggle(card.key)}>
            {card.view}
          </CollapsibleCard>
        ))}
      </removal-detail-cards>
      {confirming && <RestoreDialog vm={vm} onCancel={() => setConfirming(false)} />}
    </removal-detail-view>
  )
}

function Row({ term, children }) {
  return (
    <div className="entity-overview-row">
      <dt>{term}</dt>
      <dd>{children}</dd>
    </div>
  )
}

/**
 * Everything coming back keeps its name unless it's changed here, as it must be where the name is taken now; the server
 * says which, if any.
 */
function RestoreDialog({ vm, onCancel }) {
  const { removal, comingBack } = vm
  const [names, setNames] = useState(() => Object.fromEntries(comingBack.map((element) => [element.id, element.name])))
  const [error, setError] = useState(null)
  const blank = comingBack.some((element) => names[element.id].trim() === '')

  async function confirm() {
    setError(null)
    try {
      await vm.restore(names)
    } catch (e) {
      setError(e.message)
    }
  }

  return (
    <Dialog
      title={`Restore ${KIND_LABELS[removal.element.kind].toLowerCase()} ${removal.element.name}?`}
      onCancel={onCancel}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onCancel} disabled={vm.restoring}>
            Cancel
          </Button>
          <Button variant="secondary" onClick={confirm} disabled={vm.restoring || blank}>
            {vm.restoring ? 'Restoring…' : 'Restore'}
          </Button>
        </>
      }
    >
      <p className="definition-delete-consequence">
        {removal.alsoRemoved.length > 0 ? 'It comes back as it was, with everything removed with it.' : 'It comes back as it was.'}
      </p>
      {comingBack.length > 0 && (
        <removal-restore-names>
          {comingBack.map((element) => (
            <Input
              key={element.id}
              name={element.parent ? `${KIND_LABELS[element.kind]} on ${element.parent}` : KIND_LABELS[element.kind]}
              value={names[element.id]}
              onChange={(e) => setNames((previous) => ({ ...previous, [element.id]: e.target.value }))}
            />
          ))}
        </removal-restore-names>
      )}
      {error && (
        <p className="property-edit-error" role="alert">
          {error}
        </p>
      )}
    </Dialog>
  )
}

export default RemovalDetailView
