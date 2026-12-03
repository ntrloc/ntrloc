import { useEffect } from 'react'
import Button from '../controls/button/Button'
import Dialog from '../controls/dialog/Dialog'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import NewChangesetDialog from './NewChangesetDialog'
import './NewDraftDialog.css'

// Asked when an admin starts changing something that changes only through a changeset (roles, for now) while this
// tab is live (docs/ntrloc-changesets-plan.md step 1.6): work in an open changeset, or start one. Either way the tab
// then shows things as the changeset has them, to make the change there.
function ChooseChangesetDialog({ what, onClose }) {
  const { changesets, loadAll, selectChangeset } = useWorkspace()
  useEffect(() => {
    void loadAll()
  }, [loadAll])

  if (changesets.length === 0) return <NewChangesetDialog onClose={onClose} />

  return (
    <Dialog
      title="Choose a changeset"
      onCancel={onClose}
      actions={
        <Button variant="ghost-secondary" onClick={onClose}>
          Cancel
        </Button>
      }
    >
      <p className="new-draft-hint">
        {what} change only through a changeset, and reach live when it's applied. Work in one; you'll then see {what.toLowerCase()} as it
        has them, to make your change there.
      </p>
      {changesets.map((c) => (
        <Button
          key={c.id}
          variant="secondary"
          onClick={() => {
            selectChangeset(c)
            onClose()
          }}
        >
          Work in “{c.name}”
        </Button>
      ))}
    </Dialog>
  )
}

export default ChooseChangesetDialog
