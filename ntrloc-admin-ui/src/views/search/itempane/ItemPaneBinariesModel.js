/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { buildDraft, buildPropertyDiff, leafKey, mergeEditableGroups } from './ItemPaneViewModel'

// The binaries an item holds through each of its type's binary links (docs/ntrloc-binary-space-plan.md §5.3), and,
// while editing, what changes: binaries to attach through a binary link -- a file to upload, or a binary already
// stored (`existing`, the binary as projected) -- binaries to detach, and each link's properties. Each binary the item
// holds is projected as the binary itself, with `link`: { linkId, properties }. The draft is
// { held: { linkId: { removed, draft } }, added: [{ key, link, file | existing, draft }] }, `draft` each link's
// property draft (buildDraft). `groupsOf(link)` gives a binary link's property groups, each leaf marked editable as the
// reader's rights on the item say (binaryLinkGroups).

let nextAddedKey = 1

// A file's size in words.
export function formatSize(bytes) {
  if (typeof bytes !== 'number') return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

// A key for something added to the draft, until it's saved.
export const newAddedKey = () => nextAddedKey++

// What the reader may do with a binary link on this item (ItemEdit.BinaryLink): { attach, detach, properties }.
export const binaryLinkRights = (item, link) => item.edit?.binaryLinks?.[link.name] ?? { attach: false, detach: false, properties: [] }

// Whether the reader may change anything about the item's binaries.
export function mayEditBinaries(edit) {
  return Object.values(edit?.binaryLinks ?? {}).some((r) => r.attach || r.detach || r.properties.length > 0)
}

// A binary link's property groups (`schemaGroups`), each leaf editable only where the rights name it.
export function binaryLinkGroups(schemaGroups, rights) {
  const editable = new Set(rights.properties)
  return schemaGroups.map((group) => ({
    ...group,
    leaves: group.leaves.map((leaf) => ({ ...leaf, editable: editable.has(leafKey(group.path, leaf.name)) })),
  }))
}

// The draft an edit starts from: every binary held, kept, with its link's properties as they are.
export function binaryDraftOf(item, binaryLinks, groupsOf) {
  const held = {}
  for (const link of binaryLinks) {
    for (const holding of item.binaries?.[link.name] ?? []) {
      held[holding.link.linkId] = { removed: false, draft: buildDraft(mergeEditableGroups(groupsOf(link), holding.link.properties)) }
    }
  }
  return { held, added: [] }
}

// What the draft changes, as binary link mutations, once each added file is uploaded (`upload` resolves a file to its
// binary id): detaching first, then property changes, then attaching.
export async function binaryLinkMutations(item, binaryLinks, binaryDraft, groupsOf, upload) {
  const mutations = []
  for (const link of binaryLinks) {
    for (const holding of item.binaries?.[link.name] ?? []) {
      const change = binaryDraft.held[holding.link.linkId]
      if (!change) continue
      if (change.removed) {
        mutations.push({ type: 'DELETE', linkId: holding.link.linkId })
        continue
      }
      const diff = buildPropertyDiff(mergeEditableGroups(groupsOf(link), holding.link.properties), change.draft)
      if (Object.keys(diff).length > 0) mutations.push({ type: 'UPDATE', linkId: holding.link.linkId, properties: diff })
    }
  }
  const attached = await Promise.all(
    binaryDraft.added.map(async (added) => ({
      type: 'CREATE',
      item: { type: 'EXISTING', itemId: item.itemId },
      perspectiveName: added.link.name,
      binaryId: added.file ? await upload(added.file) : added.existing.binaryId,
      properties: buildPropertyDiff(mergeEditableGroups(groupsOf(added.link), {}), added.draft),
    })),
  )
  return [...mutations.filter((m) => m.type === 'DELETE'), ...mutations.filter((m) => m.type === 'UPDATE'), ...attached]
}

export function hasBinaryChanges(item, binaryLinks, binaryDraft, groupsOf) {
  if (binaryDraft.added.length > 0) return true
  return binaryLinks.some((link) =>
    (item.binaries?.[link.name] ?? []).some((holding) => {
      const change = binaryDraft.held[holding.link.linkId]
      if (!change) return false
      if (change.removed) return true
      const groups = mergeEditableGroups(groupsOf(link), holding.link.properties)
      return Object.keys(buildPropertyDiff(groups, change.draft)).length > 0
    }),
  )
}
