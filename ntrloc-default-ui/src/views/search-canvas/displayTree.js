/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

// What a Display menu offers, as the shared CheckboxTree's nodes, and the choice it holds as that tree's selected keys:
// each box is its own choice (a link's box shows or hides it; the boxes under it say what to show of it).

const linkPrefix = (name) => `link:${name}`

/**
 * A property tree (propertyTree) as boxes: a leaf's key is `leafKey(path)`; a group's box stands for every leaf under
 * it (cascade), holding no choice of its own.
 */
function propertyNodes(tree, leafKey, groupKey) {
  return tree.map((node) =>
    node.kind === 'leaf'
      ? { key: leafKey(node.path), label: node.name }
      : { key: groupKey(node.path), label: node.name, cascade: true, children: propertyNodes(node.children, leafKey, groupKey) },
  )
}

const leafKeysUnder = (node) => (node.children ? node.children.flatMap(leafKeysUnder) : [node.key])

/**
 * The Display menu's selection: each box its own choice (a link's box shows or hides it), except a property group's,
 * which picks or unpicks every property in it, partly ticked when some are picked.
 */
export const displaySelection = {
  stateOf(node, ancestors, keys) {
    if (!node.cascade) return { checked: keys.has(node.key), indeterminate: false, implied: false, disabled: false }
    const leaves = leafKeysUnder(node)
    const picked = leaves.filter((k) => keys.has(k)).length
    return { checked: picked > 0 && picked === leaves.length, indeterminate: picked > 0 && picked < leaves.length, implied: false, disabled: false }
  },
  toggle(node, ancestors, keys) {
    const next = new Set(keys)
    if (!node.cascade) {
      if (next.has(node.key)) next.delete(node.key)
      else next.add(node.key)
      return next
    }
    const leaves = leafKeysUnder(node)
    const all = leaves.every((k) => keys.has(k))
    leaves.forEach((k) => (all ? next.delete(k) : next.add(k)))
    return next
  },
}

/** What to show of the items reached through one link: their image, the link's own properties, their properties. */
function linkChoiceNodes(prefix, option) {
  return [
    { key: `${prefix}/image`, label: 'image' },
    ...option.linkProperties.map((p) => ({ key: `${prefix}/lp:${p}`, label: `${p} (link)` })),
    ...propertyNodes(option.itemTree ?? [], (p) => `${prefix}/ip:${p}`, (p) => `${prefix}/ig:${p}`),
  ]
}

function linkChoiceKeys(prefix, chosen) {
  return [
    ...(chosen.image ? [`${prefix}/image`] : []),
    ...[...chosen.linkProperties].map((p) => `${prefix}/lp:${p}`),
    ...[...chosen.itemProperties].map((p) => `${prefix}/ip:${p}`),
  ]
}

function linkChoiceFrom(prefix, option, keys, chosen) {
  return {
    ...chosen,
    image: keys.has(`${prefix}/image`),
    linkProperties: new Set(option.linkProperties.filter((p) => keys.has(`${prefix}/lp:${p}`))),
    itemProperties: new Set(option.itemProperties.filter((p) => keys.has(`${prefix}/ip:${p}`))),
  }
}

/** Each link, shown or not, with what to show of the items it reaches under it. */
function linkTreeNodes(options) {
  return options.map((option) => ({ key: linkPrefix(option.name), label: option.name, children: linkChoiceNodes(linkPrefix(option.name), option) }))
}

function linkTreeKeys(options, links) {
  return options.flatMap((option) => [
    ...(links[option.name].shown ? [linkPrefix(option.name)] : []),
    ...linkChoiceKeys(linkPrefix(option.name), links[option.name]),
  ])
}

function linkTreeFrom(options, keys, links) {
  return Object.fromEntries(
    options.map((option) => [
      option.name,
      { ...linkChoiceFrom(linkPrefix(option.name), option, keys, links[option.name]), shown: keys.has(linkPrefix(option.name)) },
    ]),
  )
}

const binaryPrefix = (name) => `binary:${name}`

/** Each binary link, shown or not, with its own properties under it. */
function binaryTreeNodes(options) {
  return (options ?? []).map((b) => ({
    key: binaryPrefix(b.name),
    label: b.name,
    children: b.linkProperties.map((p) => ({ key: `${binaryPrefix(b.name)}/lp:${p}`, label: `${p} (link)` })),
  }))
}

function binaryTreeKeys(options, chosen = {}) {
  return (options ?? []).flatMap((b) => [
    ...(chosen[b.name]?.shown ? [binaryPrefix(b.name)] : []),
    ...[...(chosen[b.name]?.linkProperties ?? [])].map((p) => `${binaryPrefix(b.name)}/lp:${p}`),
  ])
}

function binaryTreeFrom(options, keys) {
  return Object.fromEntries(
    (options ?? []).map((b) => [
      b.name,
      { shown: keys.has(binaryPrefix(b.name)), linkProperties: new Set(b.linkProperties.filter((p) => keys.has(`${binaryPrefix(b.name)}/lp:${p}`))) },
    ]),
  )
}

/** An item's display: its image, its properties, then each link, then each binary link (where there are any to show). */
export const resultDisplayTree = {
  nodes: (options) => [
    { key: 'image', label: 'image' },
    ...propertyNodes(options.tree, (p) => `p:${p}`, (p) => `g:${p}`),
    ...(options.facts ? [{ key: 'states', label: 'states' }, { key: 'categories', label: 'categories' }] : []),
    ...linkTreeNodes(options.links),
    ...binaryTreeNodes(options.binaryLinks),
  ],
  keys: (options, display) =>
    new Set([
      ...(display.image ? ['image'] : []),
      ...[...display.properties].map((p) => `p:${p}`),
      ...(display.states ? ['states'] : []),
      ...(display.categories ? ['categories'] : []),
      ...linkTreeKeys(options.links, display.links),
      ...binaryTreeKeys(options.binaryLinks, display.binaryLinks),
    ]),
  from: (options, keys, display) => ({
    ...display,
    image: keys.has('image'),
    properties: new Set(options.properties.filter((p) => keys.has(`p:${p}`))),
    states: options.facts ? keys.has('states') : display.states,
    categories: options.facts ? keys.has('categories') : display.categories,
    links: linkTreeFrom(options.links, keys, display.links),
    binaryLinks: binaryTreeFrom(options.binaryLinks, keys),
  }),
}

/** A group's display: what to show of its tiles (one link's items), then the linked items' own links. */
export const groupDisplayTree = {
  nodes: (option, targetLinks) => [...linkChoiceNodes('tile', option), ...linkTreeNodes(targetLinks)],
  keys: (option, targetLinks, chosen) => new Set([...linkChoiceKeys('tile', chosen), ...linkTreeKeys(targetLinks, chosen.links)]),
  from: (option, targetLinks, keys, chosen) => ({ ...linkChoiceFrom('tile', option, keys, chosen), links: linkTreeFrom(targetLinks, keys, chosen.links) }),
}
