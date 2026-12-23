/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '../controls/button/Button'
import ModifiedDot from '../controls/modified-dot/ModifiedDot'
import { useWorkspace } from '../global/viewmodel/useWorkspace'
import ReconcileDialog from './ReconcileDialog'
import './DraftNoticeBar.css'

const count = (n, one, many) => `${n} ${n === 1 ? one : many}`

// Under the header, on every screen, while this tab works in a changeset and live has done something it should
// know about: changes that need reconciling (red), and live changes to review (blue). Review… opens both lists. In
// a sandbox, it says what the sandbox shows meanwhile (docs/ntrloc-changesets-plan.md step 5.5).
function DraftNoticeBar() {
  const { changeset, sandbox, notices, needsReconciling, isAdmin } = useWorkspace()
  const [reviewing, setReviewing] = useState(false)
  if (!changeset || !isAdmin) return null
  // With nothing left, the bar goes; an open review stays until closed, rather than vanishing as its last
  // item is settled (or coming back unasked when a new one arrives).
  if (notices.length === 0 && needsReconciling === 0) return reviewing ? <ReconcileDialog onClose={() => setReviewing(false)} /> : null

  return (
    <draft-notice-bar role="status">
      {needsReconciling > 0 && (
        <span className="draft-notice-part">
          <ModifiedDot kind="reconcile" />
          {sandbox
            ? `This sandbox's changeset conflicts with live: ${count(needsReconciling, 'change needs', 'changes need')} reconciling. Until then, the sandbox shows the changeset's side.`
            : `${count(needsReconciling, 'change needs', 'changes need')} reconciling with live before this changeset can be applied`}
        </span>
      )}
      {notices.length > 0 && (
        <span className="draft-notice-part">
          <ModifiedDot kind="notice" />
          {count(notices.length, 'live change', 'live changes')} to review
        </span>
      )}
      <Button variant="ghost-secondary" onClick={() => setReviewing(true)}>
        Review…
      </Button>
      {reviewing && <ReconcileDialog onClose={() => setReviewing(false)} />}
    </draft-notice-bar>
  )
}

export default DraftNoticeBar
