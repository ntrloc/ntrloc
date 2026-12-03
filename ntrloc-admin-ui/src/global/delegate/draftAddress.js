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

/** The address of a changeset's API: /api/changesets/{changesetId}, followed by any further path segments. */
export function changesetAddress(changesetId, ...segments) {
  return [`/api/changesets/${requireId(changesetId)}`, ...segments].join('/')
}

/** The address of a sandbox's API: /api/sandbox/{sandboxId}, followed by any further path segments. */
export function sandboxAddress(sandboxId, ...segments) {
  return [`/api/sandbox/${requireId(sandboxId)}`, ...segments].join('/')
}

/** A user (or other) id as a path segment. */
export function idSegment(id) {
  return requireId(id)
}
