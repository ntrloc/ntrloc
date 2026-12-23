/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { Link } from 'react-router-dom'
import Button from '../../controls/button/Button'
import CollapsibleCard from '../../controls/collapsible-card/CollapsibleCard'
import Dialog from '../../controls/dialog/Dialog'
import Input from '../../controls/input/Input'
import ModalPopupView from '../../controls/modal/ModalPopupView'
import Select from '../../controls/select/Select'
import Switch from '../../controls/switch/Switch'
import { usePeeringViewModel } from './PeeringViewModel'
import './PeeringView.css'

// Peering (docs/domain-peering-design-summary.md §2, §11.7, §11.9): the relationships this domain sends over and
// receives over. Each is asked for by the domain that will send, and accepted or rejected by the one that will receive;
// the sender chooses, per type, what it sends and what the receiver may see live (§11.12) -- each side then has a key, and
// a fingerprint. What's lent changes the same way (§11.13): the sender proposes, the receiver decides.
// What's wrong with a relationship, said briefly, and where to see it and act on it: the Problems card on Operations.
function ProblemsPointer({ pointer }) {
  if (!pointer?.text) return null
  return (
    <p className="peering-delivery peering-delivery-bad" data-testid="peering-problems">
      {pointer.text} <Link to={pointer.to}>See it on Operations</Link>
    </p>
  )
}

function PeeringView() {
  const vm = usePeeringViewModel()

  if (vm.status !== 'ready') {
    return (
      <peering-view>
        <peering-card>
          <h3>Peering</h3>
          <p className="peering-hint">{vm.status === 'loading' ? 'Loading…' : "Peering couldn't be loaded."}</p>
        </peering-card>
      </peering-view>
    )
  }

  const { lendable, outbound, inbound, past, ready } = vm.overview
  return (
    <peering-view>
      <peering-card>
        <h3>This domain</h3>
        <SelfPanel vm={vm} overview={vm.overview} />
        {ready && <MaintenancePanel vm={vm} maintenance={vm.overview.maintenance} />}
      </peering-card>

      <peering-card>
        <peering-card-header>
          <h3>Sending to</h3>
          <Button variant="primary" onClick={vm.openAdd} disabled={!ready} title={ready ? undefined : 'Set this domain’s name and URL first'}>
            Add peer
          </Button>
        </peering-card-header>
        <p className="peering-hint">
          Domains this one lends to. Adding a peer asks for a relationship; its admin decides, and decides on any change to what you lend
          later. Before they accept, tell them the fingerprint shown here, by some other means than this screen, so they know the request
          is really from you, and check theirs with them, so you know their answers are really from them.
        </p>
        {outbound.length === 0 ? (
          <p className="peering-empty">None yet.</p>
        ) : (
          <peering-list>
            {outbound.map((r) => (
              <peering-row key={r.id}>
                <peering-row-header>
                  <span className="peering-name">{r.name}</span>
                  <span className={`peering-status peering-${r.tone}`}>{r.label}</span>
                  {r.canEdit && (
                    <Button variant="ghost-secondary" onClick={() => vm.openEdit(r)}>
                      Edit
                    </Button>
                  )}
                  {r.canMove && (
                    <Button variant="ghost-secondary" onClick={() => vm.openMove(r)}>
                      Change URL
                    </Button>
                  )}
                  <Button variant="ghost-secondary" onClick={() => void vm.check(r)} disabled={vm.busyId === r.id}>
                    {vm.busyId === r.id ? 'Checking…' : 'Check now'}
                  </Button>
                </peering-row-header>
                {r.delivery && (
                  <p className={`peering-delivery peering-delivery-${r.delivery.tone}`} data-testid="peering-delivery">
                    {r.delivery.text}
                    {r.pointer && !r.pointer.text && (
                      <>
                        {' '}
                        <Link to={r.pointer.to}>See it on Operations</Link>
                      </>
                    )}
                  </p>
                )}
                <ProblemsPointer pointer={r.pointer} />
                {r.notHeard && (
                  <p className="peering-delivery" data-testid="peering-not-heard">
                    {r.notHeard}
                  </p>
                )}
                <GrantsTable grants={r.grants} />
                <ProposalNote proposal={r.proposal} />
                <peering-detail>
                  <span>{r.url}</span>
                  <span>
                    This domain’s fingerprint <code>{r.ourFingerprint}</code>
                  </span>
                  {r.theirFingerprint && (
                    <span>
                      Their fingerprint <code>{r.theirFingerprint}</code>
                    </span>
                  )}
                  <span>{r.lookups.summary}</span>
                  <span>Asked {r.requested}</span>
                  {r.lastChecked && <span>Last checked {r.lastChecked}</span>}
                  {r.checkError && <span className="peering-error-text">Couldn't check: {r.checkError}</span>}
                  <span className="peering-id">Relationship {r.id}</span>
                </peering-detail>
              </peering-row>
            ))}
          </peering-list>
        )}
      </peering-card>

      <peering-card>
        <h3>Receiving from</h3>
        <p className="peering-hint">
          Domains that send to this one. A request proves nothing about who sent it: accept only once the requesting domain's admin
          has confirmed its fingerprint to you directly.
        </p>
        {vm.actionError && <p className="peering-error">{vm.actionError}</p>}
        {vm.actionMessage && <p className="peering-done">{vm.actionMessage}</p>}
        {inbound.length === 0 ? (
          <p className="peering-empty">No requests yet.</p>
        ) : (
          <peering-list>
            {inbound.map((r) => (
              <peering-row key={r.id} data-pending={r.canDecide || undefined}>
                <peering-row-header>
                  <span className="peering-name">{r.name}</span>
                  <span className={`peering-status peering-${r.tone}`}>{r.label}</span>
                  {r.canDecide && (
                    <>
                      <Button variant="ghost-danger" onClick={() => vm.askToDecide('reject', r)} disabled={vm.busyId === r.id}>
                        Reject
                      </Button>
                      <Button variant="primary" onClick={() => vm.askToDecide('accept', r)} disabled={vm.busyId === r.id}>
                        Accept
                      </Button>
                    </>
                  )}
                  {r.canRevoke && (
                    <Button variant="ghost-danger" onClick={() => vm.askToDecide('revoke', r)} disabled={vm.busyId === r.id}>
                      Revoke
                    </Button>
                  )}
                </peering-row-header>
                <GrantsTable grants={r.grants} />
                <ProposalNote proposal={r.proposal}>
                  {r.proposal?.pending && r.canRevoke && (
                    <>
                      <Button variant="ghost-danger" onClick={() => vm.askToDecide('decline-change', r)} disabled={vm.busyId === r.id}>
                        Decline change
                      </Button>
                      <Button variant="primary" onClick={() => vm.askToDecide('accept-change', r)} disabled={vm.busyId === r.id}>
                        Accept change
                      </Button>
                    </>
                  )}
                </ProposalNote>
                {r.arriving && (
                  <p className="peering-delivery" data-testid="peering-arriving">
                    {r.arriving}
                  </p>
                )}
                <ProblemsPointer pointer={r.pointer} />
                {r.notHeard && (
                  <p className="peering-delivery" data-testid="peering-not-heard">
                    {r.notHeard}
                  </p>
                )}
                <ChangesHere name={r.name} changes={r.changesHere} />
                <peering-detail>
                  <span>
                    Their fingerprint <code>{r.theirFingerprint}</code>
                  </span>
                  {r.ourFingerprint && (
                    <span>
                      This domain’s fingerprint <code>{r.ourFingerprint}</code>
                    </span>
                  )}
                  <span>{r.lookups.summary}</span>
                  <span>Asked {r.requested}</span>
                  {r.decided && <span>Decided {r.decided}</span>}
                  {r.lastReceived && <span>Last received {r.lastReceived}</span>}
                  <span className="peering-id">Relationship {r.id}</span>
                </peering-detail>
              </peering-row>
            ))}
          </peering-list>
        )}
      </peering-card>

      {past.length > 0 && (
        <peering-past>
          <CollapsibleCard title={`Past relationships (${past.length})`} expanded={vm.pastExpanded} onToggle={vm.togglePast}>
            <p className="peering-hint">
              Rejected or revoked: final either way. Nothing more goes over them, and what was received over a revoked one has been
              removed. To work with that domain again, ask for a new relationship.
            </p>
            <peering-list>
              {past.map((r) => (
                <peering-row key={r.id}>
                  <peering-row-header>
                    <span className="peering-name">
                      {r.direction} {r.name}
                    </span>
                    <span className={`peering-status peering-${r.tone}`}>{r.label}</span>
                  </peering-row-header>
                  <peering-detail>
                    <span>Asked {r.requested}</span>
                    {r.decided && <span>Decided {r.decided}</span>}
                    <span className="peering-id">Relationship {r.id}</span>
                  </peering-detail>
                </peering-row>
              ))}
            </peering-list>
          </CollapsibleCard>
        </peering-past>
      )}

      {vm.editorOpen && <PeerDialog vm={vm} lendable={lendable} />}
      {vm.moveOpen && <MoveDialog vm={vm} />}
      <ModalPopupView open={vm.confirmation != null} message={vm.confirmation} onConfirm={vm.confirm} onCancel={vm.cancelDecision} />
    </peering-view>
  )
}

// What this domain calls itself to peers and where they reach it, set here. Peers can be set up once both are; a
// change is told to every peer, and while any relationship is open they can't be removed.
function SelfPanel({ vm, overview }) {
  if (!vm.editingSelf) {
    return (
      <peering-self data-testid="peering-self">
        <peering-fields>
          <Input name="Known to peers as" editable={false} value={overview.domain} />
          <Input name="Reached by peers at" editable={false} value={overview.url} />
        </peering-fields>
        <peering-maintenance-actions>
          {overview.removable && (
            <Button variant="ghost-danger" onClick={() => void vm.removeSelf()} disabled={vm.busyId === 'self'}>
              Remove
            </Button>
          )}
          <Button variant="secondary" onClick={vm.changeSelf}>
            Change
          </Button>
        </peering-maintenance-actions>
      </peering-self>
    )
  }
  return (
    <peering-self data-testid="peering-self" data-editing="true">
      <p className="peering-hint">
        {overview.ready
          ? 'Peers are told at their next check, within a minute. Keep the old URL working until each shows it has heard.'
          : 'What peers will know this domain as, and the URL they reach it at. Peers can be set up once both are set.'}
      </p>
      <peering-fields>
        <Input
          name="Known to peers as"
          value={vm.selfName}
          onChange={(e) => vm.setSelfName(e.target.value)}
          placeholder="Warehouse"
          aria-label="Known to peers as"
        />
        <Input
          name="Reached by peers at"
          value={vm.selfUrl}
          onChange={(e) => vm.setSelfUrl(e.target.value)}
          placeholder="https://warehouse.example.com"
          aria-label="Reached by peers at"
        />
      </peering-fields>
      {vm.selfUrl.trim() !== '' && vm.selfUrlError && <p className="peering-message">{vm.selfUrlError}</p>}
      {vm.selfError && <p className="peering-error">{vm.selfError}</p>}
      <peering-maintenance-actions>
        {overview.ready && (
          <Button variant="ghost-secondary" onClick={vm.cancelSelf}>
            Cancel
          </Button>
        )}
        <Button variant="primary" onClick={vm.saveSelf} disabled={!vm.canSaveSelf}>
          {vm.selfBusy ? 'Saving…' : 'Save'}
        </Button>
      </peering-maintenance-actions>
    </peering-self>
  )
}

// Where a peer this domain sends to is reached: it says so itself when it moves, so this is for one that moved before
// it could.
function MoveDialog({ vm }) {
  return (
    <Dialog
      title={`Where ${vm.moving.name} is reached`}
      onCancel={vm.closeMove}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={vm.closeMove}>
            Cancel
          </Button>
          <Button variant="primary" onClick={vm.submitMove} disabled={!vm.canMove}>
            Change
          </Button>
        </>
      }
    >
      <peering-dialog>
        <p className="peering-hint">
          {vm.moving.name} tells this domain itself when its URL changes. Change it here only if it moved before it could, and
          this domain can’t reach it any more.
        </p>
        <Input name="URL" value={vm.moveUrl} onChange={(e) => vm.setMoveUrl(e.target.value)} aria-label="URL" />
        {vm.moveUrl.trim() !== '' && vm.moveUrlError && <p className="peering-message">{vm.moveUrlError}</p>}
        {vm.moveError && <p className="peering-error">{vm.moveError}</p>}
      </peering-dialog>
    </Dialog>
  )
}

// What a relationship lends, per type: what's sent of its items, and whether they can be seen.
// Taking peering down here on purpose (docs/ntrloc-operational-problems-design.md §3.3, core repo): peers are told so,
// with until when and why, hold what they'd send, and send it once it's back.
function MaintenancePanel({ vm, maintenance }) {
  if (maintenance.on) {
    return (
      <peering-maintenance data-testid="peering-maintenance" data-on="true">
        <p>
          <strong>Down for maintenance</strong> since {maintenance.since}
          {maintenance.until ? `, back at ${maintenance.until}` : ''}. Domains sending here are told so
          {maintenance.note ? ` (“${maintenance.note}”)` : ''}, and hold what they’d send until it’s back.
        </p>
        <Button variant="primary" onClick={() => void vm.bringBack()} disabled={vm.busyId === 'maintenance'}>
          {vm.busyId === 'maintenance' ? 'Bringing back…' : 'Bring back'}
        </Button>
      </peering-maintenance>
    )
  }
  if (!vm.maintenanceFormOpen) {
    return (
      <peering-maintenance data-testid="peering-maintenance">
        <p className="peering-hint">
          Taking this domain down for maintenance tells every domain sending here, so they hold what they’d send rather than raise an
          alarm, and send it once you bring it back.
        </p>
        <Button variant="secondary" onClick={vm.openMaintenance}>
          Take down for maintenance
        </Button>
      </peering-maintenance>
    )
  }
  return (
    <peering-maintenance data-testid="peering-maintenance">
      <peering-fields>
        <Input
          name="Back at (if you know)"
          type="datetime-local"
          value={vm.maintenanceUntil}
          onChange={(e) => vm.setMaintenanceUntil(e.target.value)}
          aria-label="Back at"
        />
        <Input
          name="What to tell them (optional)"
          value={vm.maintenanceNote}
          onChange={(e) => vm.setMaintenanceNote(e.target.value)}
          placeholder="Moving to a new server"
          aria-label="What to tell them"
        />
      </peering-fields>
      {vm.maintenanceError && <p className="peering-error">{vm.maintenanceError}</p>}
      <peering-maintenance-actions>
        <Button variant="ghost-secondary" onClick={vm.closeMaintenance}>
          Cancel
        </Button>
        <Button variant="primary" onClick={vm.takeDown} disabled={vm.maintenanceBusy}>
          {vm.maintenanceBusy ? 'Taking down…' : 'Take down'}
        </Button>
      </peering-maintenance-actions>
    </peering-maintenance>
  )
}

function GrantsTable({ grants }) {
  if (grants.length === 0) return null
  return (
    <table className="peering-grants">
      <thead>
        <tr>
          <th>Type</th>
          <th>Sent</th>
          <th>Can see</th>
        </tr>
      </thead>
      <tbody>
        {grants.map((g) => (
          <tr key={g.type}>
            <td>{g.type}</td>
            <td>
              {g.sends}
              {g.note && <span className="peering-note"> ({g.note})</span>}
            </td>
            <td>{g.sees ? 'Yes' : 'No'}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

// A change to what's lent (§11.13): pending, with what it would do (and, for the receiver, the decision), or the last
// one's outcome.
function ProposalNote({ proposal, children }) {
  if (!proposal) return null
  return (
    <peering-proposal data-pending={proposal.pending || undefined}>
      <peering-row-header>
        <span className={`peering-status peering-${proposal.tone}`}>{proposal.label}</span>
        <span className="peering-when">{proposal.pending ? `Proposed ${proposal.proposed}` : proposal.decided}</span>
        {children}
      </peering-row-header>
      {proposal.changes.length > 0 && (
        <ul>
          {proposal.changes.map((c) => (
            <li key={c}>{c}</li>
          ))}
        </ul>
      )}
    </peering-proposal>
  )
}

// What changed here because the other domain changed what it lends (§9.8): applied as it arrived, said here.
function ChangesHere({ name, changes }) {
  if (!changes || changes.length === 0) return null
  return (
    <peering-proposal>
      <peering-row-header>
        <span className="peering-label">Changed by {name}</span>
      </peering-row-header>
      <ul>
        {changes.map((c) => (
          <li key={c.key}>
            {c.description} <span className="peering-when">{c.when}</span>
          </li>
        ))}
      </ul>
    </peering-proposal>
  )
}

// Adding a peer, or changing what's lent to one: per type, what's sent of its items and whether they can see them.
function PeerDialog({ vm, lendable }) {
  const editing = vm.editing
  return (
    <Dialog
      title={editing ? `What to lend ${editing.name}` : 'Add peer'}
      onCancel={vm.closeEditor}
      size="medium"
      actions={
        <>
          <Button variant="ghost-secondary" onClick={vm.closeEditor}>
            Cancel
          </Button>
          <Button variant="primary" onClick={vm.submit} disabled={!vm.canSubmit}>
            {submitLabel(editing, vm.submitting)}
          </Button>
        </>
      }
    >
      <peering-dialog>
        {editing ? (
          <p className="peering-hint">
            {editing.name} decides: nothing changes until they accept. Proposing again replaces a change they haven't decided on.
          </p>
        ) : (
          <>
            <Input
              name="Other domain's URL"
              value={vm.url}
              onChange={(e) => vm.setUrl(e.target.value)}
              placeholder="https://warehouse.example.com"
              onKeyDown={(e) => e.key === 'Enter' && vm.canSubmit && vm.submit()}
            />
            {vm.url.trim() !== '' && vm.urlError && <p className="peering-message">{vm.urlError}</p>}
          </>
        )}
        <peering-lends>
          <span className="peering-label">What to lend</span>
          <p className="peering-hint">
            For each type: what they receive of its items -- placeholders (empty proxies they can link to), copies (kept up to date,
            read and searched there), or nothing -- and whether they may see its items here, reading and searching them live.
            Placeholders, and types they receive nothing of, need access. Only a domain able to hold copies accepts them. Copies
            bring what their type is built on -- the types it's a kind of, and its traits -- so it reads the same there.
            Links between types you lend can be followed either way.
          </p>
          {vm.copiesNote && <p className="peering-hint">{vm.copiesNote}</p>}
          {lendable.map((type) => (
            <peering-choice key={type}>
              <span className="peering-name">{type}</span>
              <Select value={vm.sendOf(type)} onChange={(e) => vm.setSend(type, e.target.value)} aria-label={`What they receive of ${type}`}>
                {vm.sendOptions.map((o) => (
                  <option key={o.value} value={o.value} disabled={o.disabled}>
                    {o.label}
                  </option>
                ))}
              </Select>
              <Switch on={vm.accessOf(type)} onChange={() => vm.toggleAccess(type)} label={`Let them see ${type}`} />
              <span>can see</span>
              <span className="peering-choice-result">{vm.choiceOf(type)}</span>
            </peering-choice>
          ))}
          {vm.lendProblems.map((problem) => (
            <p key={problem} className="peering-message">
              {problem}
            </p>
          ))}
        </peering-lends>
        {vm.changes.length > 0 && (
          <peering-proposal>
            <span className="peering-label">If they accept</span>
            <ul>
              {vm.changes.map((c) => (
                <li key={c}>{c}</li>
              ))}
            </ul>
          </peering-proposal>
        )}
        {vm.editorError && <p className="peering-error">{vm.editorError}</p>}
      </peering-dialog>
    </Dialog>
  )
}

function submitLabel(editing, submitting) {
  if (submitting) return editing ? 'Proposing…' : 'Asking…'
  return editing ? 'Propose change' : 'Ask for a relationship'
}

export default PeeringView
