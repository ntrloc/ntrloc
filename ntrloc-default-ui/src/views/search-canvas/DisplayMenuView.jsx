/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import CheckboxTree from '@ntrloc/ui-controls/checkbox-tree/CheckboxTree'
import { selectEach } from '@ntrloc/ui-controls/checkbox-tree/checkboxTreeSelection'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import { groupDisplayTree, resultDisplayTree } from './displayTree'

/** The Display button and its tree of choices, each box its own; a link's branch starts open only if it's shown. */
function DisplayTree({ nodes, keys, onChange }) {
  return (
    <PopoverButton summary="Display" portal>
      <display-menu-panel>
        <CheckboxTree nodes={nodes} selectedKeys={keys} onChange={onChange} selection={selectEach} defaultExpanded={(node) => keys.has(node.key)} />
      </display-menu-panel>
    </PopoverButton>
  )
}

/** What each result shows: the type's properties, then each link, with what to show of it nested under it. */
function DisplayMenuView({ options, display, onChange }) {
  const keys = resultDisplayTree.keys(options, display)
  return <DisplayTree nodes={resultDisplayTree.nodes(options)} keys={keys} onChange={(next) => onChange(resultDisplayTree.from(options, next, display))} />
}

/** What a group's tiles show: the link's and the linked items' properties, then the linked items' own links. */
export function GroupDisplayMenuView({ option, targetLinks, chosen, onChange }) {
  const keys = groupDisplayTree.keys(option, targetLinks, chosen)
  return (
    <DisplayTree
      nodes={groupDisplayTree.nodes(option, targetLinks)}
      keys={keys}
      onChange={(next) => onChange(groupDisplayTree.from(option, targetLinks, next, chosen))}
    />
  )
}

export default DisplayMenuView
