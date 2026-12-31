/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import FieldLabel from '@ntrloc/ui-controls/field-label/FieldLabel'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Input from '@ntrloc/ui-controls/input/Input'
import CheckboxOptionList from '@ntrloc/ui-controls/option-list/CheckboxOptionList'
import Select from '@ntrloc/ui-controls/select/Select'
import Switch from '@ntrloc/ui-controls/switch/Switch'
import { useState } from 'react'
import { displayValue, multiValued, present } from './propertyTree'

/** What the change still needs of something, beside it. */
export function Reasons({ reasons }) {
  return reasons?.map((reason) => (
    <p key={reason} className="change-reason">
      {reason}
    </p>
  ))
}

const listOptions = (property) => property.values.map((v) => (typeof v === 'object' ? v : { value: v, label: String(v) }))

const inputTypeOf = (type) => ({ INTEGER: 'number', DECIMAL: 'number', DATE: 'date' })[type] ?? 'text'

/**
 * A property's value, by its type: a list's values, a switch for a boolean, else typed in; one holding several values
 * picks them from its list, or types each in. path: what it's known by (its dot-path), its name being its label.
 */
export function Field({ property, value, onChange, path = property.name }) {
  if (multiValued(property)) return <MultiField property={property} value={value} onChange={onChange} path={path} />
  if (property.type === 'BOOLEAN') return <Switch name={property.name} on={value === true} onChange={onChange} />
  if (property.values?.length) {
    return (
      <Input name={property.name}>
        <Select value={value ?? ''} onChange={(e) => onChange(e.target.value)} aria-label={path}>
          <option value="">—</option>
          {listOptions(property).map((option) => (
            <option key={option.value} value={option.value}>
              {option.label ?? option.value}
            </option>
          ))}
        </Select>
      </Input>
    )
  }
  return <Input name={property.name} value={value ?? ''} type={inputTypeOf(property.type)} onChange={(e) => onChange(e.target.value)} aria-label={path} />
}

let nextValueKey = 1

/** keys, as many as there are values: cut short, or with new ones added. */
function fitKeys(keys, count) {
  if (keys.length === count) return keys
  if (keys.length > count) return keys.slice(0, count)
  return [...keys, ...Array.from({ length: count - keys.length }, () => nextValueKey++)]
}

/** Several values: picked from the property's list, or each typed in, with ✕ to take one out and + to add another. */
function MultiField({ property, value, onChange, path }) {
  const values = Array.isArray(value) ? value : []
  // A key per typed value, kept with it, so taking one out doesn't move the others' inputs.
  const [kept, setKept] = useState([])
  const keys = fitKeys(kept, values.length)
  if (keys !== kept) setKept(keys)
  const remove = (i) => {
    setKept(keys.filter((_, j) => j !== i))
    onChange(values.filter((_, j) => j !== i))
  }
  const add = () => {
    setKept([...keys, nextValueKey++])
    onChange([...values, ''])
  }
  return (
    <multi-field role="group" aria-label={path}>
      <FieldLabel>{property.name}</FieldLabel>
      {property.values?.length ? (
        <CheckboxOptionList options={listOptions(property)} selectedValues={values} onChange={onChange} />
      ) : (
        <>
          {values.map((v, i) => (
            <multi-field-value key={keys[i]}>
              <input
                className="input-control-field"
                type={inputTypeOf(property.type)}
                value={v ?? ''}
                aria-label={`${path} ${i + 1}`}
                onChange={(e) => onChange(values.map((old, j) => (j === i ? e.target.value : old)))}
              />
              <IconButton icon="x" label={`Remove ${path} ${i + 1}`} onClick={() => remove(i)} />
            </multi-field-value>
          ))}
          <Button variant="ghost-secondary" icon="plus" onClick={add}>
            Add value
          </Button>
        </>
      )}
    </multi-field>
  )
}

/**
 * A property tree's fields (propertyTree): each group a heading over its own, indented. valueAt(path), changedAt(path)
 * and reasonsAt(path): each field's value, whether it's changed, and what the pending change needs of it. A property the
 * user may not change (editable false) shows its value, not a field.
 */
export function PropertyFields({ tree, valueAt, changedAt = () => false, reasonsAt = () => undefined, onChange }) {
  return tree.map((node) => (
    <PropertyNode key={node.path} node={node} valueAt={valueAt} changedAt={changedAt} reasonsAt={reasonsAt} onChange={onChange} />
  ))
}

function PropertyNode({ node, valueAt, changedAt, reasonsAt, onChange }) {
  if (node.kind === 'group') {
    return (
      <field-group>
        <span className="field-group-name">{node.name}</span>
        <PropertyFields tree={node.children} valueAt={valueAt} changedAt={changedAt} reasonsAt={reasonsAt} onChange={onChange} />
      </field-group>
    )
  }
  if (node.property.editable === false) {
    return (
      <change-field data-read-only="" aria-label={node.path}>
        <FieldLabel>{node.name}</FieldLabel>
        <span className="read-only-value">{present(valueAt(node.path)) ? displayValue(valueAt(node.path)) : '—'}</span>
      </change-field>
    )
  }
  return (
    <change-field data-changed={changedAt(node.path) ? '' : undefined}>
      <Field property={node.property} path={node.path} value={valueAt(node.path)} onChange={(v) => onChange(node.path, v, node.property)} />
      <Reasons reasons={reasonsAt(node.path)} />
    </change-field>
  )
}
