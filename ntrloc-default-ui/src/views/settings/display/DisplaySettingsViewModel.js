/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import { displayOptions, startingDisplay } from '../../search-canvas/displayChoice'
import { resultDisplayTree } from '../../search-canvas/displayTree'
import { typeColor } from '../../search-canvas/typeColor'

/**
 * How each item type shows, in these settings (display.types[name]: its color, and what its items show, `shown`, the
 * Display menu's keys): the types, the one picked to change, and changes to it, handing onChange the settings changed.
 * Unset, a type has its automatic colour and the default display.
 */
export function useDisplaySettingsViewModel(schema, settings, onChange) {
  const types = (schema?.items ?? []).filter((t) => !t.abstractType).toSorted((a, b) => a.name.localeCompare(b.name))
  const [pickedName, setPickedName] = useState(types[0]?.name ?? null)
  const picked = types.find((t) => t.name === pickedName) ?? types[0]
  const chosen = settings.display?.types?.[picked?.name] ?? {}
  const options = displayOptions(schema, picked, { withBinaries: true })

  function change(name, edit) {
    const all = { ...settings.display?.types }
    const next = { ...all[name], ...edit }
    for (const key of Object.keys(next)) if (next[key] === undefined) delete next[key]
    if (Object.keys(next).length > 0) all[name] = next
    else delete all[name]
    onChange({ ...settings, display: { ...settings.display, types: all } })
  }

  return {
    types,
    picked,
    pick: setPickedName,
    colorOf: (name) => typeColor(name, settings),
    color: picked ? typeColor(picked.name, settings) : null,
    colorChosen: chosen.color !== undefined,
    setColor: (color) => change(picked.name, { color: color ?? undefined }),
    tree: resultDisplayTree.nodes(options),
    shownKeys: resultDisplayTree.keys(options, startingDisplay(settings, picked?.name, options)),
    shownChosen: chosen.shown !== undefined,
    setShown: (keys) => change(picked.name, { shown: keys ? [...keys] : undefined }),
  }
}
