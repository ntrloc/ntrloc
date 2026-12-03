import { useState } from 'react'
import Switch from '../controls/switch/Switch'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import NewNamedDialog from './NewNamedDialog'

// Starts a sandbox and enters it: an environment overlaying live, for trying things out (and inviting users to), with
// nothing it does reaching live. It can show the changeset the tab is working in, applied; otherwise live as it is.
function NewSandboxDialog({ onClose }) {
  const { changeset, startSandbox } = useWorkspace()
  const [showChangeset, setShowChangeset] = useState(Boolean(changeset))
  return (
    <NewNamedDialog
      title="New sandbox"
      what="sandbox"
      create={(name) => startSandbox(name, showChangeset ? changeset.id : null)}
      onClose={onClose}
    >
      {changeset && (
        <Switch name={`Show “${changeset.name}”`} on={showChangeset} onChange={setShowChangeset} label={`Show changeset “${changeset.name}” in it`} />
      )}
      <p className="new-draft-hint">Nothing done in a sandbox reaches live.</p>
    </NewNamedDialog>
  )
}

export default NewSandboxDialog
