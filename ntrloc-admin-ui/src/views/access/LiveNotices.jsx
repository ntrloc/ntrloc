/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '../../controls/button/Button'
import ModifiedDot from '../../controls/modified-dot/ModifiedDot'
import { useWorkspace } from '../../global/viewmodel/useWorkspace'
import { describeNotice, describeNoticeOrigin } from './permissions/grantModel'
import { useGrantChanges } from './permissions/useGrantChanges'
import './LiveNotices.css'

// In a draft: what has changed in live about this user or group since the draft started, each change in
// words with who made it, and Acknowledge (docs/ntrloc-system-model-notes.md §13.6). Each stays until
// acknowledged, on its own; nothing here stops the draft being applied.
function LiveNotices({ principal }) {
  const { acknowledgeNotice } = useWorkspace()
  const notices = useGrantChanges().noticesFor(principal)
  const [error, setError] = useState(null)
  const [working, setWorking] = useState(false)

  if (notices.length === 0) return null

  async function acknowledge(notice) {
    setWorking(true)
    setError(null)
    try {
      await acknowledgeNotice(notice)
    } catch (e) {
      setError(e.message)
    }
    setWorking(false)
  }

  return (
    <live-notices role="region" aria-label="Changed in live">
      <h3>
        <ModifiedDot kind="notice" />
        Changed in live since this changeset started
      </h3>
      <ul>
        {notices.map((notice) => (
          <li key={notice.latest.elementKey}>
            <span className="live-notice-main">
              <span>{describeNotice(notice)}</span>
              <span className="live-notice-origin">{describeNoticeOrigin(notice)}</span>
            </span>
            <Button variant="ghost-secondary" onClick={() => void acknowledge(notice)} disabled={working}>
              Acknowledge
            </Button>
          </li>
        ))}
      </ul>
      {error && <p className="live-notice-error">{error}</p>}
    </live-notices>
  )
}

export default LiveNotices
