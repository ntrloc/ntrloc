/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import { useLocation } from 'react-router-dom'
import { act, byArea, useProblems } from '../../global/model/ProblemsModel'
import { layoutFor } from './problems/problemLayouts'

/**
 * The Problems card: the server's current problems, by area, each with a layout of its own if its kind has one, and its
 * actions. One action at a time. An action that fails says so on the card, naming the problem, since the problem may be
 * gone from the list read again after it (refused because it was resolved meanwhile).
 */
export function useProblemsCardViewModel() {
  const { status, problems } = useProblems()
  // Come from the Peering screen's pointer: that relationship's problems are marked, and the first scrolled to.
  const peer = new URLSearchParams(useLocation().search).get('peer')
  const [running, setRunning] = useState(null) // `${key}/${actionId}` while it runs
  const [error, setError] = useState(null) // what went wrong, naming the problem

  async function run(problem, action) {
    setRunning(`${problem.key}/${action.id}`)
    setError(null)
    try {
      await act(problem, action)
    } catch (e) {
      setError(`${problem.view.summary}: ${e.message}`)
    } finally {
      setRunning(null)
    }
  }

  return {
    status,
    groups: byArea(problems).map((group) => ({
      ...group,
      problems: group.problems.map((problem) => ({
        ...problem,
        Layout: layoutFor(problem),
        focused: peer !== null && problem.fields?.peer?.relationshipId === peer,
        isRunning: (action) => running === `${problem.key}/${action.id}`,
      })),
    })),
    focus: peer,
    error,
    busy: running !== null,
    run,
  }
}
