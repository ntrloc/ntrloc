/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import './OptionList.css'

/** A single-select list, used in a PopoverButton where a native select can't open where it should. */
function OptionList({ options, value, onChange }) {
  return (
    <ul className="option-list" role="listbox">
      {options.map((opt) => (
        <li key={opt.value} role="option" aria-selected={opt.value === value}>
          <button
            type="button"
            className={`option-list-option${opt.value === value ? ' option-list-option-selected' : ''}`}
            onClick={() => onChange(opt.value)}
          >
            {/* A controlled list's own label is nullable server-side (AllowedValue.label) -- an
                option with no label of its own falls back to showing its raw value rather than
                rendering an empty, un-clickable-looking row. */}
            {opt.label ?? opt.value}
          </button>
        </li>
      ))}
    </ul>
  )
}

export default OptionList
