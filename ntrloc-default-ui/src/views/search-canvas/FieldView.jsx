/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Input from '@ntrloc/ui-controls/input/Input'
import Select from '@ntrloc/ui-controls/select/Select'
import Switch from '@ntrloc/ui-controls/switch/Switch'

/** What the change still needs of something, beside it. */
export function Reasons({ reasons }) {
  return reasons?.map((reason) => (
    <p key={reason} className="change-reason">
      {reason}
    </p>
  ))
}

/** A property's value, by its type: a list's values, a switch for a boolean, else typed in. */
export function Field({ property, value, onChange }) {
  if (property.type === 'BOOLEAN') return <Switch name={property.name} on={value === true} onChange={onChange} />
  if (property.values?.length) {
    return (
      <Input name={property.name}>
        <Select value={value ?? ''} onChange={(e) => onChange(e.target.value)} aria-label={property.name}>
          <option value="">—</option>
          {property.values.map((v) => {
            const option = typeof v === 'object' ? v : { value: v }
            return (
              <option key={option.value} value={option.value}>
                {option.label ?? option.value}
              </option>
            )
          })}
        </Select>
      </Input>
    )
  }
  const inputType = { INTEGER: 'number', DECIMAL: 'number', DATE: 'date' }[property.type] ?? 'text'
  return <Input name={property.name} value={value ?? ''} type={inputType} onChange={(e) => onChange(e.target.value)} aria-label={property.name} />
}
