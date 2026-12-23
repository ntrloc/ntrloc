/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import ChooseChangesetDialog from './ChooseChangesetDialog'

// For something that changes only in a changeset (docs/ntrloc-changesets-plan.md): `inChangesetOr(action)` runs the
// action when the tab works in a changeset, and otherwise asks for one (`chooser`, to render). `what` names what's
// being changed, plural ("Groups").
export function useChangesetChooser(what) {
  const { changeset } = useWorkspace()
  const [asking, setAsking] = useState(false)
  return {
    inChangeset: changeset !== null,
    inChangesetOr: (action) => (changeset ? action() : setAsking(true)),
    chooser: asking ? <ChooseChangesetDialog what={what} onClose={() => setAsking(false)} /> : null,
  }
}
