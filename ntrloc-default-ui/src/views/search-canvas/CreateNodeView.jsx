/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Input from '@ntrloc/ui-controls/input/Input'
import Select from '@ntrloc/ui-controls/select/Select'
import Switch from '@ntrloc/ui-controls/switch/Switch'
import { useEffect, useState } from 'react'
import { submitMutation, validateMutation } from '../../global/api'
import { LinkedTile } from './ResultTileView'
import { createRequest, emptyDraft, requirementsBySubject } from './createRequest'
import { dragNode } from './dragNode'
import { typeColor } from './typeColor'

/** How long the draft has to stay unchanged before it's checked again. */
const CHECK_DELAY_MS = 300

const NO_DETAILS = { image: true, linkProperties: new Set(), itemProperties: new Set() }

function Reasons({ reasons }) {
  return reasons?.map((reason) => (
    <p key={reason} className="create-reason">
      {reason}
    </p>
  ))
}

/** A property's value, by its type: a list's values, a switch for a boolean, else typed in. */
function Field({ property, value, onChange }) {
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
  return <Input name={property.name} value={value ?? ''} type={inputType} onChange={(e) => onChange(e.target.value)} />
}

/**
 * One link of the draft: the existing items it links to, each a reference tile with the link's own properties, and a
 * place to drop another (a search result or a linked item, dragged here).
 */
function LinkSection({ name, link, references, reasons, takePulled, onAdd, onRemove, onValue }) {
  const [over, setOver] = useState(false)
  const accepts = (item) => item && (!link.targets?.length || link.targets.includes(item.itemType))
  return (
    <create-link>
      <span className="result-row-name">{name}</span>
      {references.map((reference, i) => (
        <create-reference key={reference.item.itemId}>
          <LinkedTile link={{ item: reference.item, properties: {} }} chosen={NO_DETAILS} />
          <create-reference-fields>
            {(link.properties ?? []).map((p) => (
              <Field key={p.name} property={p} value={reference.values[p.name]} onChange={(v) => onValue(i, p.name, v)} />
            ))}
          </create-reference-fields>
          <IconButton icon="x" label={`Remove ${reference.item.displayLabel}`} onClick={() => onRemove(i)} />
        </create-reference>
      ))}
      <create-drop
        data-over={over ? '' : undefined}
        onDragOver={(e) => {
          if (!accepts(takePulled())) return
          e.preventDefault()
          e.dataTransfer.dropEffect = 'copy'
          setOver(true)
        }}
        onDragLeave={() => setOver(false)}
        onDrop={(e) => {
          setOver(false)
          const item = takePulled()
          if (!accepts(item)) return
          e.preventDefault()
          e.stopPropagation()
          onAdd(item)
        }}
      >
        Drop {link.targets?.join(' or ') ?? 'an item'} here
      </create-drop>
      <Reasons reasons={reasons} />
    </create-link>
  )
}

/**
 * A create on the canvas: not an item but a container of what's being made, submitted together as one request when
 * it's ready. For now one new item, its properties typed in, linked to existing items dropped onto it (each joining it
 * as a reference tile). What the request still needs is shown beside what it's about, as it's checked. Once made, the
 * new item goes onto the canvas and the node starts again, ready for the next.
 */
function CreateNodeView({ node, schema, selected, onMove, onFocus, onClose, takePulled, onCreated }) {
  const types = schema?.items.filter((t) => !t.abstractType) ?? []
  const [typeName, setTypeName] = useState(types[0]?.name ?? '')
  const [draft, setDraft] = useState(emptyDraft)
  const [validation, setValidation] = useState(null)
  const [busy, setBusy] = useState(false)
  const [problems, setProblems] = useState([])
  const [created, setCreated] = useState(null)
  const type = types.find((t) => t.name === typeName)

  useEffect(() => {
    if (!type) return
    let current = true
    const timer = setTimeout(() => {
      validateMutation(createRequest(type, draft)).then(
        (result) => current && setValidation(result),
        (e) => current && setValidation({ ready: false, problems: [{ path: '', message: e.message }] }),
      )
    }, CHECK_DELAY_MS)
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [type, draft])

  function chooseType(name) {
    setTypeName(name)
    setDraft(emptyDraft())
    setValidation(null)
    setProblems([])
    setCreated(null)
  }

  const setValue = (name, value) => setDraft((d) => ({ ...d, values: { ...d.values, [name]: value } }))
  const setReferences = (linkName, change) => setDraft((d) => ({ ...d, links: { ...d.links, [linkName]: change(d.links[linkName] ?? []) } }))

  async function create() {
    setBusy(true)
    setProblems([])
    try {
      const response = await submitMutation(createRequest(type, draft))
      const itemId = response.items[0].itemId
      setCreated(typeName)
      onCreated({ itemId, itemType: typeName, displayLabel: '' })
      setDraft(emptyDraft())
    } catch (e) {
      setProblems(e.problems?.length ? e.problems : [{ path: '', message: e.message }])
    } finally {
      setBusy(false)
    }
  }

  const reasons = requirementsBySubject(validation)
  const allProblems = [...(validation?.problems ?? []), ...problems]

  return (
    <create-node style={{ left: node.x, top: node.y, zIndex: node.z }} onPointerDown={onFocus} data-selected={selected ? '' : undefined}>
      <canvas-node-header onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>New {typeName}</span>
        <canvas-node-buttons>
          <IconButton icon="x" label="Close create" onClick={onClose} />
        </canvas-node-buttons>
      </canvas-node-header>
      <create-node-body>
        <Select value={typeName} onChange={(e) => chooseType(e.target.value)} aria-label="Item type">
          {types.map((t) => (
            <option key={t.name} value={t.name}>
              {t.name}
            </option>
          ))}
        </Select>
        {type && (
          <create-draft>
            <result-tile-type style={{ background: typeColor(typeName) }}>{typeName} (new)</result-tile-type>
            <create-draft-body>
              {type.properties.map((p) => (
                <create-field key={p.name}>
                  <Field property={p} value={draft.values[p.name]} onChange={(v) => setValue(p.name, v)} />
                  <Reasons reasons={reasons[p.name]} />
                </create-field>
              ))}
              {Object.entries(type.links ?? {}).map(([name, link]) => (
                <LinkSection
                  key={name}
                  name={name}
                  link={link}
                  references={draft.links[name] ?? []}
                  reasons={reasons[`link:${name}`]}
                  takePulled={takePulled}
                  onAdd={(item) =>
                    setReferences(name, (all) => (all.some((r) => r.item.itemId === item.itemId) ? all : [...all, { item, values: {} }]))
                  }
                  onRemove={(i) => setReferences(name, (all) => all.filter((_, j) => j !== i))}
                  onValue={(i, prop, v) => setReferences(name, (all) => all.map((r, j) => (j === i ? { ...r, values: { ...r.values, [prop]: v } } : r)))}
                />
              ))}
            </create-draft-body>
          </create-draft>
        )}
        {allProblems.map((p) => (
          <p key={`${p.path}:${p.message}`} className="create-reason">
            {p.message}
          </p>
        ))}
        {created && <p className="create-done">Created a new {created}: it's on the canvas.</p>}
        <Button className="create-node-submit" onClick={create} disabled={!type || busy || !validation?.ready}>
          {busy ? 'Creating…' : 'Create'}
        </Button>
      </create-node-body>
    </create-node>
  )
}

export default CreateNodeView
