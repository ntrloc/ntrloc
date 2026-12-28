/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/** What can be shown of a type's results: its properties, and per link the link's and the linked items' properties. */
export function displayOptions(schema, type) {
  if (!type) return { properties: [], links: [] }
  const links = Object.entries(type.links ?? {}).map(([name, link]) => {
    const target = schema.items.find((t) => t.name === link.targets?.[0])
    return {
      name,
      linkProperties: (link.properties ?? []).map((p) => p.name),
      itemProperties: (target?.properties ?? []).map((p) => p.name),
    }
  })
  return { properties: type.properties.map((p) => p.name), links }
}

/** The default: images, every property, every link with its own properties, linked items by name (and image) only. */
export function defaultDisplay(options) {
  return {
    image: true,
    properties: new Set(options.properties),
    links: Object.fromEntries(
      options.links.map((l) => [l.name, { shown: true, image: true, linkProperties: new Set(l.linkProperties), itemProperties: new Set() }]),
    ),
  }
}

export function toggled(set, value) {
  const next = new Set(set)
  if (next.has(value)) next.delete(value)
  else next.add(value)
  return next
}
