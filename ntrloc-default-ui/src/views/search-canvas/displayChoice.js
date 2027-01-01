/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

import { resultDisplayTree } from './displayTree'
import { leavesOf, propertyTree, treeOf } from './propertyTree'

const pathsOf = (tree) => leavesOf(tree).map((leaf) => leaf.path)

/**
 * What can be shown of a type's items: its properties (by path, nested ones included, with `tree`, the groups they're
 * in), per link the link's properties and the linked items' (by path, with `itemTree`), and per binary link its own
 * properties (by path) — only where items come with their binaries (`withBinaries`), as a loaded item does and a
 * search's results don't — and its states and categories (`facts`), which both have.
 */
export function displayOptions(schema, type, { withBinaries = false, facts = true } = {}) {
  if (!type) return { properties: [], tree: [], links: [], binaryLinks: [], facts: false }
  const links = Object.entries(type.links ?? {}).map(([name, link]) => {
    const itemTree = treeOf(schema.items.find((t) => t.name === link.targets?.[0]))
    return { name, linkProperties: (link.properties ?? []).map((p) => p.name), itemProperties: pathsOf(itemTree), itemTree }
  })
  const tree = treeOf(type)
  const binaryLinks = withBinaries
    ? Object.entries(type.binaryLinks ?? {}).map(([name, link]) => ({ name, linkProperties: pathsOf(propertyTree(link.properties, link.groups)) }))
    : []
  return { properties: pathsOf(tree), tree, links, binaryLinks, facts }
}

/**
 * The default: images, every property, every link with its own properties, linked items by name (and image) only, and
 * every binary link with its own properties, and states and categories.
 */
export function defaultDisplay(options) {
  return {
    states: true,
    categories: true,
    binaryLinks: binaryLinksShown(options),
    image: true,
    properties: new Set(options.properties),
    links: Object.fromEntries(
      options.links.map((l) => [l.name, { shown: true, image: true, linkProperties: new Set(l.linkProperties), itemProperties: new Set() }]),
    ),
  }
}

/**
 * What a type's items show to start with: what the user chose for it in settings (display.types[name].shown, the
 * Display menu's keys; anything no longer offered left out), else the default.
 */
export function startingDisplay(settings, typeName, options) {
  const shown = settings?.display?.types?.[typeName]?.shown
  const fallback = defaultDisplay(options)
  return Array.isArray(shown) ? resultDisplayTree.from(options, new Set(shown), fallback) : fallback
}

/** Every binary link the options offer, shown with all its own properties. */
const binaryLinksShown = (options) =>
  Object.fromEntries((options.binaryLinks ?? []).map((b) => [b.name, { shown: true, linkProperties: new Set(b.linkProperties) }]))

export function toggled(set, value) {
  const next = new Set(set)
  if (next.has(value)) next.delete(value)
  else next.add(value)
  return next
}
