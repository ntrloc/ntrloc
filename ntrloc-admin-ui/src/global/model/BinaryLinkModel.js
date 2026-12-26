/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { useSchemaSnapshot } from './SchemaCache'
import { toPropertyTree, toSource } from './propertyTreeShaping'
import { fetchAcceptableBinaries } from '../delegate/SchemaDelegate'

/**
 * An item type's or trait's binary links, each the item end of an item–binary link type: its name, how many binaries it
 * holds, and the binary type or trait it accepts (null: any binary). Shaped like LinkModel's links, so the same views
 * show them: the far end is the binary type or trait accepted, and there's no way back.
 */
function toBinaryLinkDetails(adminSchema, owner) {
  return Object.entries(owner?.binaryLinks ?? {}).map(([name, perspective]) => ({
    id: perspective.id,
    linkId: perspective.linkId,
    name,
    description: perspective.description ?? '',
    accepts: perspective.accepts ?? null,
    cardinality: { min: perspective.minCardinality, max: perspective.maxCardinality },
    target: { name: perspective.accepts ?? 'any binary', kind: 'binary' },
    reverse: null,
    symmetric: false,
    inherited: Boolean(perspective.definedIn),
    source: perspective.definedIn ? toSource(adminSchema, perspective.definedIn) : null,
  }))
}

/** A binary link type's own properties and groups, in their own top-level list on the wire, as an item link's are. */
function toBinaryLinkPropertyTree(adminSchema, linkId) {
  const link = (adminSchema.binaryLinks ?? []).find((l) => l.id === linkId)
  return link ? toPropertyTree(link, adminSchema) : { properties: [], groups: [] }
}

export function useBinaryLinkModel() {
  const schema = useSchemaSnapshot()
  return {
    getItemTypeBinaryLinkDetails: (itemTypeId) =>
      schema ? toBinaryLinkDetails(schema, schema.items.find((item) => item.id === itemTypeId)) : [],
    getTraitBinaryLinkDetails: (traitId) =>
      schema ? toBinaryLinkDetails(schema, schema.traits.find((trait) => trait.id === traitId)) : [],
    getBinaryLinkPropertyTree: (linkId) =>
      schema ? toBinaryLinkPropertyTree(schema, linkId) : { properties: [], groups: [] },
  }
}

/**
 * What a binary link can accept, fetched once: [] until it arrives. Binary types change only when the server starts.
 */
let acceptable = null
export function useAcceptableBinaries() {
  const [shown, setShown] = useState(acceptable ?? [])
  useEffect(() => {
    if (acceptable) return
    let live = true
    fetchAcceptableBinaries()
      .then((found) => {
        acceptable = found
        if (live) setShown(found)
      })
      .catch(() => {})
    return () => {
      live = false
    }
  }, [])
  return shown
}
