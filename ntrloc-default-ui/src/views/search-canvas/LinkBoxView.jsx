/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { Field } from './FieldView'

const present = (v) => v !== null && v !== undefined && v !== ''

/**
 * One existing link's own box, apart from the item it links to: the link properties the display picks (`names`), and,
 * editing, those as fields (`defs`, their definitions) with ✕ to remove the link, or ↺ once it's removed. `change`: the
 * link's pending change ({ values, removed }), shown in either mode. Reading, a box with nothing to show isn't drawn.
 * removable: whether ✕ is offered; editing, a box with neither ✕ nor fields isn't drawn either.
 */
function LinkBoxView({ names, defs, values, change, editing, label, removable = true, onValue, onRemove, onRestore, style, className }) {
  const shown = { ...values, ...change?.values }
  const removed = change?.removed === true
  if (!editing) {
    const rows = names.filter((n) => present(shown[n]))
    if (rows.length === 0 && !removed) return null
    return (
      <link-box style={style} className={className} data-removed={removed ? '' : undefined}>
        {rows.map((n) => (
          <link-box-row key={n} data-changed={change && n in change.values ? '' : undefined}>
            <span className="result-row-name">{n}</span>
            <span className="link-box-value">{String(shown[n])}</span>
          </link-box-row>
        ))}
        {rows.length === 0 && <span className="link-box-value">{label}</span>}
      </link-box>
    )
  }
  if (!removable && !removed && defs.length === 0) return null
  return (
    <link-box style={style} className={className} data-editing="" data-removed={removed ? '' : undefined} onPointerDown={(e) => e.stopPropagation()}>
      <link-box-header>
        {removed ? (
          <IconButton icon="undo" label={`Keep this ${label} link`} onClick={onRestore} />
        ) : (
          removable && <IconButton icon="x" label={`Remove this ${label} link`} onClick={onRemove} />
        )}
      </link-box-header>
      {!removed &&
        defs.map((p) => (
          <change-field key={p.name} data-changed={change && p.name in change.values ? '' : undefined}>
            <Field property={p} value={shown[p.name]} onChange={(v) => onValue(p.name, v, values?.[p.name])} />
          </change-field>
        ))}
    </link-box>
  )
}

export default LinkBoxView
