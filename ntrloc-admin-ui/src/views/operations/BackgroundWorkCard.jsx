/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useBackgroundWorkCardViewModel } from './BackgroundWorkCardViewModel'

function count(n, one, many) {
  return `${n.toLocaleString()} ${n === 1 ? one : many}`
}

function time(iso) {
  return new Date(iso).toLocaleString()
}

function percent(done, left) {
  const all = done + left
  return all === 0 ? 100 : Math.round((done / all) * 100)
}

function percentDone(pass) {
  return percent(pass.itemsDone, pass.itemsLeft)
}

// One type a sandbox is working out: starting, or how many of its items are left.
function typeProgress(type) {
  const progress = type.starting ? 'starting' : type.itemsLeft.toLocaleString()
  return `${type.itemTypeName}: ${progress}`
}

function passState(pass) {
  if (pass.stoppedReason) return { text: `Stopped: ${pass.stoppedReason}`, tone: 'error' }
  if (pass.stalled) return { text: `No progress since ${time(pass.progressedAt ?? pass.startedAt)}`, tone: 'warning' }
  return null
}

// What the system is doing on its own (docs/ntrloc-changesets-plan.md steps 5.6 and 5.7): recalculating a type's
// existing items after its pipeline changed, sandboxes working out their own categories, and moving a type's items up
// to its new revision when they already meet it (docs/ntrloc-schema-evolution-plan.md step 2.4). Visibility only;
// nothing here can be paused or cancelled yet.
function BackgroundWorkCard() {
  const vm = useBackgroundWorkCardViewModel()

  if (vm.status !== 'ready') {
    return (
      <operations-card>
        <h3>Background work</h3>
        <p className="operations-hint">{vm.status === 'loading' ? 'Loading…' : "The background work couldn't be loaded."}</p>
      </operations-card>
    )
  }

  return (
    <operations-card data-testid="background-work">
      <operations-card-header>
        <h3>Background work</h3>
      </operations-card-header>
      <p className="operations-hint">
        Work the system does on its own, such as recalculating items&apos; categories after a pipeline change, in live or in a sandbox, or
        moving items and links up to their type&apos;s new revision. It carries on whichever node is running, and this list keeps up as it goes.
      </p>
      {vm.recalculations.length === 0 &&
      vm.sandboxes.length === 0 &&
      vm.promotions.length === 0 &&
      vm.linkPromotions.length === 0 &&
      vm.cardinalityPromotions.length === 0 &&
      vm.transitionCountsDue === 0 &&
      vm.other.length === 0 ? (
        <p className="background-work-empty">Nothing under way.</p>
      ) : (
        <background-work-list>
          {vm.recalculations.map((pass) => {
            const state = passState(pass)
            return (
              <background-work-row key={pass.itemTypeId} data-item-type={pass.itemTypeName}>
                <background-work-title>
                  Recalculating categories: <strong>{pass.itemTypeName}</strong>
                </background-work-title>
                <background-work-bar role="progressbar" aria-valuenow={percentDone(pass)} aria-valuemin={0} aria-valuemax={100}>
                  <span style={{ width: `${percentDone(pass)}%` }} />
                </background-work-bar>
                <background-work-detail data-testid="background-work-progress">
                  {count(pass.itemsDone, 'item', 'items')} done, {count(pass.itemsLeft, 'item', 'items')} left
                  {pass.itemsChanged > 0 && `; ${count(pass.itemsChanged, 'item', 'items')} moved`}
                  {pass.failures > 0 && `; ${count(pass.failures, 'item', 'items')} couldn't be done`}
                </background-work-detail>
                <background-work-detail>
                  Started {time(pass.startedAt)}
                  {pass.requestedBy && ` by ${pass.requestedBy}`}
                </background-work-detail>
                {state && <background-work-detail className={`background-work-${state.tone}`}>{state.text}</background-work-detail>}
              </background-work-row>
            )
          })}
          {vm.promotions.map((pass) => {
            const done = percent(pass.itemsChecked, pass.itemsLeft)
            return (
              <background-work-row key={`promotion:${pass.itemTypeId}`} data-promotion={pass.itemTypeName}>
                <background-work-title>
                  Moving items up to revision {pass.toRevision}: <strong>{pass.itemTypeName}</strong>
                </background-work-title>
                <background-work-bar role="progressbar" aria-valuenow={done} aria-valuemin={0} aria-valuemax={100}>
                  <span style={{ width: `${done}%` }} />
                </background-work-bar>
                <background-work-detail data-testid="background-work-promotion-progress">
                  {count(pass.itemsChecked, 'item', 'items')} checked, {count(pass.itemsLeft, 'item', 'items')} left
                  {pass.itemsPromoted > 0 && `; ${count(pass.itemsPromoted, 'item', 'items')} moved up`}
                </background-work-detail>
                <background-work-detail>Started {time(pass.startedAt)}</background-work-detail>
                {pass.stalled && (
                  <background-work-detail className="background-work-warning">
                    No progress since {time(pass.progressedAt ?? pass.startedAt)}
                  </background-work-detail>
                )}
              </background-work-row>
            )
          })}
          {vm.cardinalityPromotions.map((pass) => {
            const done = percent(pass.itemsChecked, pass.itemsLeft)
            return (
              <background-work-row key={`cardinality-promotion:${pass.perspectiveId}`} data-cardinality-promotion={pass.perspectiveName}>
                <background-work-title>
                  Moving items up to link count revision {pass.toRevision}: <strong>{pass.perspectiveName}</strong>
                </background-work-title>
                <background-work-bar role="progressbar" aria-valuenow={done} aria-valuemin={0} aria-valuemax={100}>
                  <span style={{ width: `${done}%` }} />
                </background-work-bar>
                <background-work-detail data-testid="background-work-cardinality-promotion-progress">
                  {count(pass.itemsChecked, 'item', 'items')} checked, {count(pass.itemsLeft, 'item', 'items')} left
                  {pass.itemsPromoted > 0 && `; ${count(pass.itemsPromoted, 'item', 'items')} moved up`}
                </background-work-detail>
                <background-work-detail>Started {time(pass.startedAt)}</background-work-detail>
                {pass.stalled && (
                  <background-work-detail className="background-work-warning">
                    No progress since {time(pass.progressedAt ?? pass.startedAt)}
                  </background-work-detail>
                )}
              </background-work-row>
            )
          })}
          {vm.linkPromotions.map((pass) => {
            const done = percent(pass.linksChecked, pass.linksLeft)
            return (
              <background-work-row key={`link-promotion:${pass.linkTypeId}`} data-link-promotion={pass.linkTypeName}>
                <background-work-title>
                  Moving links up to revision {pass.toRevision}: <strong>{pass.linkTypeName}</strong>
                </background-work-title>
                <background-work-bar role="progressbar" aria-valuenow={done} aria-valuemin={0} aria-valuemax={100}>
                  <span style={{ width: `${done}%` }} />
                </background-work-bar>
                <background-work-detail data-testid="background-work-link-promotion-progress">
                  {count(pass.linksChecked, 'link', 'links')} checked, {count(pass.linksLeft, 'link', 'links')} left
                  {pass.linksPromoted > 0 && `; ${count(pass.linksPromoted, 'link', 'links')} moved up`}
                </background-work-detail>
                <background-work-detail>Started {time(pass.startedAt)}</background-work-detail>
                {pass.stalled && (
                  <background-work-detail className="background-work-warning">
                    No progress since {time(pass.progressedAt ?? pass.startedAt)}
                  </background-work-detail>
                )}
              </background-work-row>
            )
          })}
          {vm.transitionCountsDue > 0 && (
            <background-work-row key="transition-counts" data-transition-counts>
              <background-work-title>Counting today&apos;s transition progress</background-work-title>
              <background-work-detail>{count(vm.transitionCountsDue, 'count', 'counts')} left</background-work-detail>
            </background-work-row>
          )}
          {vm.sandboxes.map((sandbox) => (
            <background-work-row key={sandbox.sandboxId} data-sandbox={sandbox.sandboxName}>
              <background-work-title>
                Working out categories in sandbox <strong>{sandbox.sandboxName}</strong>
              </background-work-title>
              <background-work-detail data-testid="background-work-sandbox-progress">
                {count(sandbox.itemsLeft, 'item', 'items')} left
                {sandbox.types.length > 0 && ` (${sandbox.types.map(typeProgress).join(', ')})`}
                {sandbox.itemsQueued > 0 && `; ${count(sandbox.itemsQueued, 'live edit', 'live edits')} to take in`}
                {sandbox.failures > 0 && `; ${count(sandbox.failures, 'item', 'items')} couldn't be done`}
              </background-work-detail>
              <background-work-detail>Started {time(sandbox.startedAt)}</background-work-detail>
              {sandbox.stalled && (
                <background-work-detail className="background-work-warning">
                  No progress since {time(sandbox.progressedAt ?? sandbox.startedAt)}
                </background-work-detail>
              )}
            </background-work-row>
          ))}
          {vm.other.map((w, i) => {
            const done = w.total ? percent(w.done ?? 0, w.total - (w.done ?? 0)) : null
            return (
              <background-work-row key={`${w.kind}:${w.scope ?? ''}:${i}`} data-kind={w.kind}>
                <background-work-title>{w.label}</background-work-title>
                {done !== null && (
                  <background-work-bar role="progressbar" aria-valuenow={done} aria-valuemin={0} aria-valuemax={100}>
                    <span style={{ width: `${done}%` }} />
                  </background-work-bar>
                )}
                {w.total != null && <background-work-detail>{(w.done ?? 0).toLocaleString()} of {w.total.toLocaleString()} done</background-work-detail>}
                {w.startedAt && <background-work-detail>Started {time(w.startedAt)}</background-work-detail>}
                {w.stalled && (
                  <background-work-detail className="background-work-warning">No progress since {time(w.progressedAt ?? w.startedAt)}</background-work-detail>
                )}
              </background-work-row>
            )
          })}
        </background-work-list>
      )}
      {vm.failures.length > 0 && (
        <background-work-failures>
          <h4>Items that couldn&apos;t be recalculated</h4>
          <p className="operations-hint">Skipped so the rest could go on. They&apos;re tried again when their type&apos;s pipeline next changes.</p>
          <ul>
            {vm.failures.map((f) => (
              <li key={`${f.itemTypeId}:${f.itemId}`}>
                <code>{f.itemId}</code> ({f.itemTypeName}): {f.reason}
              </li>
            ))}
          </ul>
        </background-work-failures>
      )}
    </operations-card>
  )
}

export default BackgroundWorkCard
