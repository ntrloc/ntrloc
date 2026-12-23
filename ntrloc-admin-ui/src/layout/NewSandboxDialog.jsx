/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Switch from '../controls/switch/Switch'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import NewNamedDialog from './NewNamedDialog'

// Starts a sandbox and enters it: an environment overlaying live, for trying things out (and inviting users to), with
// nothing it does reaching live. The changeset the tab works in can be attached to it: it's then the sandbox's, changed
// only there until the sandbox closes (docs/ntrloc-changesets-plan.md Phase 5). Otherwise it shows live as it is.
function NewSandboxDialog({ onClose }) {
  const { changeset, sandbox, startSandbox } = useWorkspace()
  // From a sandbox, the changeset is that sandbox's, and can't be attached to another.
  const attachable = changeset && !sandbox ? changeset : null
  const [showChangeset, setShowChangeset] = useState(Boolean(attachable))
  return (
    <NewNamedDialog
      title="New sandbox"
      what="sandbox"
      create={(name) => startSandbox(name, showChangeset && attachable ? attachable.id : null)}
      onClose={onClose}
    >
      {attachable && (
        <Switch name={`Attach “${attachable.name}”`} on={showChangeset} onChange={setShowChangeset} label={`Attach changeset “${attachable.name}” to it`} />
      )}
      <p className="new-draft-hint">Nothing done in a sandbox reaches live.</p>
    </NewNamedDialog>
  )
}

export default NewSandboxDialog
