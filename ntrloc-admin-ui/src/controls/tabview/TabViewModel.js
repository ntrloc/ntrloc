/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'

/** Which tab is active: its own, unless given activeKey and onActiveKeyChange. */
export function useTabViewModel(sections, controlledActiveKey, onActiveKeyChange) {
  const [internalActiveKey, setInternalActiveKey] = useState(sections[0]?.key)
  const isControlled = controlledActiveKey !== undefined
  const activeKey = isControlled ? controlledActiveKey : internalActiveKey
  const activeSection = sections.find((section) => section.key === activeKey) ?? sections[0]

  function selectTab(key) {
    if (!isControlled) setInternalActiveKey(key)
    onActiveKeyChange?.(key)
  }

  return { activeKey, activeSection, selectTab }
}
