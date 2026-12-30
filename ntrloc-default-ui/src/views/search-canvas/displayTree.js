/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

// What a Display menu offers, as the shared CheckboxTree's nodes, and the choice it holds as that tree's selected keys:
// each box is its own choice (a link's box shows or hides it; the boxes under it say what to show of it).

const linkPrefix = (name) => `link:${name}`

/** What to show of the items reached through one link: their image, the link's own properties, their properties. */
function linkChoiceNodes(prefix, option) {
  return [
    { key: `${prefix}/image`, label: 'image' },
    ...option.linkProperties.map((p) => ({ key: `${prefix}/lp:${p}`, label: `${p} (link)` })),
    ...option.itemProperties.map((p) => ({ key: `${prefix}/ip:${p}`, label: p })),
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

/** A result's display: its image, its properties, then each link. */
export const resultDisplayTree = {
  nodes: (options) => [
    { key: 'image', label: 'image' },
    ...options.properties.map((p) => ({ key: `p:${p}`, label: p })),
    ...linkTreeNodes(options.links),
  ],
  keys: (options, display) =>
    new Set([...(display.image ? ['image'] : []), ...[...display.properties].map((p) => `p:${p}`), ...linkTreeKeys(options.links, display.links)]),
  from: (options, keys, display) => ({
    ...display,
    image: keys.has('image'),
    properties: new Set(options.properties.filter((p) => keys.has(`p:${p}`))),
    links: linkTreeFrom(options.links, keys, display.links),
  }),
}

/** A group's display: what to show of its tiles (one link's items), then the linked items' own links. */
export const groupDisplayTree = {
  nodes: (option, targetLinks) => [...linkChoiceNodes('tile', option), ...linkTreeNodes(targetLinks)],
  keys: (option, targetLinks, chosen) => new Set([...linkChoiceKeys('tile', chosen), ...linkTreeKeys(targetLinks, chosen.links)]),
  from: (option, targetLinks, keys, chosen) => ({ ...linkChoiceFrom('tile', option, keys, chosen), links: linkTreeFrom(targetLinks, keys, chosen.links) }),
}
