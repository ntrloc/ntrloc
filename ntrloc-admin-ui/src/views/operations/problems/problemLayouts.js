/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { ItemsFailing, PeerInMaintenance, PeerNotRecognised, PeerUnreachable, Refused, TypeHeld } from './PeeringProblems'

// Layouts of their own for kinds the admin UI knows (docs/ntrloc-operational-problems-design.md §2.5), by kind as the
// server sends it ("peering.peer-unreachable"). Each is a component given { problem } -- its fields, view and actions --
// and { actions }, the action buttons, already wired, to place where it likes. A kind with none here is shown with its
// general view (GeneralProblem).
export const PROBLEM_LAYOUTS = {
  'peering.peer-unreachable': PeerUnreachable,
  'peering.peer-in-maintenance': PeerInMaintenance,
  'peering.peer-not-recognised': PeerNotRecognised,
  'peering.type-held': TypeHeld,
  'peering.items-failing': ItemsFailing,
  'peering.type-refused': Refused,
  'peering.items-refused': Refused,
}

export function layoutFor(problem) {
  return PROBLEM_LAYOUTS[problem.kind] ?? null
}
