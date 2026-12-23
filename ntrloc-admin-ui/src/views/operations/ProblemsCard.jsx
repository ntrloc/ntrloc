/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef } from 'react'
import { Link } from 'react-router-dom'
import Button from '../../controls/button/Button'
import { useProblemsCardViewModel } from './ProblemsCardViewModel'
import { time } from './problems/problemTime'


function Actions({ problem, busy, run }) {
  if (problem.actions.length === 0) return null
  return (
    <problem-actions>
      {problem.actions.map((action) => (
        <Button key={action.id} variant="secondary" title={action.explanation} disabled={busy} onClick={() => void run(problem, action)}>
          {problem.isRunning(action) ? `${action.label}…` : action.label}
        </Button>
      ))}
    </problem-actions>
  )
}

// What any problem can show without its kind being known here: summary, since when, detail, link, actions.
function GeneralProblem({ problem, actions }) {
  const { summary, detail, link } = problem.view
  return (
    <>
      <problem-summary>{summary}</problem-summary>
      <problem-since>Since {time(problem.since)}</problem-since>
      {detail && <problem-detail>{detail}</problem-detail>}
      {link && (
        <Link className="problem-link" to={link.path}>
          {link.label}
        </Link>
      )}
      {actions}
    </>
  )
}

// Everything the server can't do that needs an admin, from every part of it (docs/ntrloc-operational-problems-design.md
// §2.5): first on the Operations screen, kept up to date as problems appear and clear.
function ProblemsCard() {
  const vm = useProblemsCardViewModel()
  const card = useRef(null)
  const ready = vm.status === 'ready'
  // Pointed at some problems: scrolled to, once they're shown.
  useEffect(() => {
    if (ready && vm.focus) card.current?.querySelector('problem-row[data-focused]')?.scrollIntoView({ block: 'center' })
  }, [ready, vm.focus])

  if (vm.status !== 'ready') {
    return (
      <operations-card data-testid="problems">
        <h3>Problems</h3>
        <p className="operations-hint">{vm.status === 'loading' ? 'Loading…' : "The problems couldn't be loaded."}</p>
      </operations-card>
    )
  }

  return (
    <operations-card data-testid="problems" ref={card}>
      <operations-card-header>
        <h3>Problems</h3>
      </operations-card-header>
      {vm.error && <p className="operations-error problems-error">{vm.error}</p>}
      {vm.groups.length === 0 ? (
        <p className="problems-none">No problems.</p>
      ) : (
        vm.groups.map((group) => (
          <problem-area key={group.area} data-area={group.area}>
            <h4>{group.label}</h4>
            {group.problems.map((problem) => {
              const actions = <Actions problem={problem} busy={vm.busy} run={vm.run} />
              const Layout = problem.Layout ?? GeneralProblem
              return (
                <problem-row key={problem.key} data-kind={problem.kind} data-severity={problem.severity} data-focused={problem.focused || undefined}>
                  <Layout problem={problem} actions={actions} />
                </problem-row>
              )
            })}
          </problem-area>
        ))
      )}
    </operations-card>
  )
}

export default ProblemsCard
