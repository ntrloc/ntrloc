/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import { applySchemaMutations } from '../../../global/delegate/SchemaDelegate'
import { reload } from '../../../global/model/SchemaCache'
import { useRemovals } from '../../../global/model/RemovalModel'

/** Kinds with a name of their own, which a restore can change when the name is taken now. */
const RENAMEABLE = new Set(['item-type', 'trait', 'perspective', 'property-group', 'property'])

/** One removal, and restoring it: everything it took comes back, under new names where given. */
export function useRemovalDetailViewModel(removalId, navigation) {
  const { status, removals } = useRemovals()
  const [restoring, setRestoring] = useState(false)
  const removal = removals.find((candidate) => candidate.removalId === removalId) ?? null
  const comingBack = removal ? [removal.element, ...removal.alsoRemoved].filter((element) => RENAMEABLE.has(element.kind)) : []

  // `names`: element id -> name, as entered; only changed ones are sent.
  async function restore(names) {
    setRestoring(true)
    try {
      const renamed = Object.fromEntries(
        comingBack.filter((element) => names[element.id].trim() !== element.name).map((element) => [element.id, names[element.id].trim()]),
      )
      await applySchemaMutations([{ type: 'RESTORE', id: removal.element.id, names: renamed }])
      await reload('restored')
      const { kind, id } = removal.element
      if (kind === 'item-type') navigation.selectItemType(id)
      else if (kind === 'trait') navigation.selectTrait(id)
      else navigation.closeRemoval()
    } finally {
      setRestoring(false)
    }
  }

  return { status, removal, comingBack, restoring, restore }
}
