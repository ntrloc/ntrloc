import { fetchInstalled as peeringInstalled } from '../../views/peering/PeeringDelegate'

// The admin UI's own views that depend on an optional feature: each is offered only when its feature is on. Peering
// (on when ntrloc.peering.domain is set) is the only one so far. Asked once at startup, as extensions are.
export async function loadOptionalViews() {
  return { peering: await peeringInstalled() }
}
