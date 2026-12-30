/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/** The draft's own reference in the request; guidance names it "$" + this. */
export const DRAFT_REF = 'draft'

/** A typed-in value as the property's type takes it; blank is no value at all. */
function valueOf(text, type) {
  if (text === '' || text === null || text === undefined) return undefined
  if (type === 'INTEGER') return Number.parseInt(text, 10)
  if (type === 'DECIMAL') return Number.parseFloat(text)
  if (type === 'BOOLEAN') return text === true || text === 'true'
  return text
}

function typedProperties(values, properties) {
  return Object.fromEntries(
    properties.map((p) => [p.name, valueOf(values[p.name], p.type)]).filter(([, v]) => v !== undefined && !Number.isNaN(v)),
  )
}

/**
 * The one mutation request a create node makes: its draft item, and each link to an existing item it holds, with the
 * link's properties. draft: { values, links: { linkName: [{ item, values }] } }.
 */
export function createRequest(type, draft) {
  return {
    items: [{ type: 'CREATE', refId: DRAFT_REF, itemTypeName: type.name, properties: typedProperties(draft.values, type.properties) }],
    itemLinks: Object.entries(draft.links).flatMap(([linkName, references]) =>
      references.map((reference) => ({
        type: 'CREATE',
        item: { type: 'NEW', refId: DRAFT_REF },
        perspectiveName: linkName,
        target: { type: 'EXISTING', itemId: reference.item.itemId },
        properties: typedProperties(reference.values, type.links[linkName].properties ?? []),
      })),
    ),
  }
}

/** The draft's requirements, by what they're about: property name, or "link:" + link name; each a list of reasons. */
export function requirementsBySubject(validation) {
  const bySubject = {}
  for (const requirement of validation?.requirements ?? []) {
    const { property, link } = requirement.subject
    const key = link ? `link:${link}` : property
    if (!key) continue
    bySubject[key] = [...(bySubject[key] ?? []), ...(requirement.because ?? [])]
  }
  return bySubject
}

export const emptyDraft = () => ({ values: {}, links: {} })
