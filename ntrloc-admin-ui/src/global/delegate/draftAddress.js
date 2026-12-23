/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Ids reach request URLs, so each is checked to be what the server issues (a UUID) before it's used;
// anything else is refused rather than sent.
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

function isId(value) {
  return typeof value === 'string' && UUID.test(value)
}

function requireId(value) {
  if (!isId(value)) throw new Error('Not a valid id')
  return encodeURIComponent(value)
}

// Which sandbox each open changeset is attached to, as last read (WorkspaceContext keeps it current). An attached
// changeset is its sandbox's, and is addressed through it (docs/ntrloc-changesets-plan.md Phase 5).
const attachedTo = new Map()

/** Records where changesets are attached: [{ id, sandbox: { id } | null }]. */
export function rememberAttachments(changesets) {
  attachedTo.clear()
  changesets.forEach((c) => c.sandbox && attachedTo.set(c.id, c.sandbox.id))
}

/** Records one changeset attached to a sandbox (or, with null, detached). */
export function rememberAttachment(changesetId, sandboxId) {
  if (sandboxId) attachedTo.set(changesetId, sandboxId)
  else attachedTo.delete(changesetId)
}

/**
 * The address of a changeset's API, followed by any further path segments: /api/changesets/{changesetId} while it's
 * detached, /api/sandbox/{sandboxId}/changeset while it's attached to a sandbox.
 */
export function changesetAddress(changesetId, ...segments) {
  requireId(changesetId)
  const sandboxId = attachedTo.get(changesetId)
  const base = sandboxId ? `/api/sandbox/${requireId(sandboxId)}/changeset` : `/api/changesets/${requireId(changesetId)}`
  return [base, ...segments].join('/')
}

/** The address of a sandbox's API: /api/sandbox/{sandboxId}, followed by any further path segments. */
export function sandboxAddress(sandboxId, ...segments) {
  return [`/api/sandbox/${requireId(sandboxId)}`, ...segments].join('/')
}

/** A user (or other) id as a path segment. */
export function idSegment(id) {
  return requireId(id)
}
