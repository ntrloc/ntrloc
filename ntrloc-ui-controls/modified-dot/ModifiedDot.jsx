/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import './ModifiedDot.css'

export const MODIFIED_LABEL = 'Changed in this changeset'
export const RECONCILE_LABEL = 'Needs reconciling with live'
export const NOTICE_LABEL = 'Changed in live'

const LABELS = { modified: MODIFIED_LABEL, reconcile: RECONCILE_LABEL, notice: NOTICE_LABEL }
/** Nothing to draw: the dot is the image's own background (ModifiedDot.css). */
const EMPTY_IMAGE = 'data:image/svg+xml,%3Csvg xmlns=%22http://www.w3.org/2000/svg%22/%3E'

// A small dot beside anything that leads to (or is) a change the current draft makes, so an admin can
// follow the dots from anywhere down to what changed. `kind`: "modified" (amber), a change the draft
// makes; "notice" (blue), live changed something here since the draft started; "reconcile" (red), live
// has moved underneath a change the draft makes. Where several apply, the strongest shows (strongestMark).
function ModifiedDot({ kind = 'modified' }) {
  const label = LABELS[kind] ?? MODIFIED_LABEL
  return <img className="modified-dot" data-kind={kind} src={EMPTY_IMAGE} alt={label} title={label} />
}

export default ModifiedDot
