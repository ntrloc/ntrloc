/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import './OptionList.css'
import './CheckboxOptionList.css'

/** A multi-select list of checkboxes, staying open as values are picked. */
function CheckboxOptionList({ options, selectedValues, onChange }) {
  const selected = new Set(selectedValues)

  function toggle(value) {
    const next = new Set(selected)
    if (next.has(value)) next.delete(value)
    else next.add(value)
    onChange(Array.from(next))
  }

  return (
    <ul className="option-list" role="listbox" aria-multiselectable="true">
      {options.map((opt) => (
        <li key={opt.value} role="option" aria-selected={selected.has(opt.value)}>
          <label className="checkbox-option-list-option">
            <input type="checkbox" checked={selected.has(opt.value)} onChange={() => toggle(opt.value)} />
            {/* A controlled list's own label is nullable server-side (AllowedValue.label) -- an
                option with no label of its own falls back to showing its raw value rather than
                rendering a blank row next to the checkbox. */}
            {opt.label ?? opt.value}
          </label>
        </li>
      ))}
    </ul>
  )
}

export default CheckboxOptionList
