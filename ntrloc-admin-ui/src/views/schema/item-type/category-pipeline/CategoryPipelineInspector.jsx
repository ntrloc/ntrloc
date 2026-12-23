/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Switch from '../../../../controls/switch/Switch'
import Button from '../../../../controls/button/Button'
import IconButton from '../../../../controls/icon-button/IconButton'
import DiagramInspector, { InspectorField } from '../../../../controls/diagram/DiagramInspector'
import CheckboxOptionList from '../../../../controls/option-list/CheckboxOptionList'
import OptionList from '../../../../controls/option-list/OptionList'
import PopoverButton from '../../../../controls/popover-button/PopoverButton'
import { countedScope, nodeIdOf, predicateAt, subjectOf, within } from './pipelineDraft'
import SubjectPicker from './SubjectPicker'
import TestPicker, { NumberField } from './TestPicker'
import { COUNT_QUANTIFIERS, countQuantifierOf } from './countQuantifiers'
import { subjectEnd } from './pipelineTests'

const QUANTITY_JOIN = { ALL: ' and ', ANY: ' or ' }

// A gate in words: "Always" with no conditions, otherwise its conditions joined by how many of them
// have to hold.
function describeGate(gate, pinDescriptions) {
  const pins = gate?.conditionOutputPinIds ?? []
  if (pins.length === 0) return 'Always'
  const texts = pins.map((pin) => pinDescriptions.get(pin) ?? 'an unknown condition')
  if (gate.quantity === 'NONE') return texts.length === 1 ? `Not ${texts[0]}` : `None of: ${texts.join('; ')}`
  return texts.join(QUANTITY_JOIN[gate.quantity] ?? ' and ')
}

// The blocks that act on categories: what each is called, and what its categories field says it does.
const CATEGORY_BLOCKS = {
  ADD_CATEGORIES: { kind: 'Add categories', what: 'Adds' },
  REMOVE_CATEGORIES: { kind: 'Remove categories', what: 'Removes' },
  SET_CATEGORIES: { kind: 'Set categories', what: 'Sets' },
}

// Which of the item type's categories a block (or a Select's test) adds, removes or sets: chosen from a
// checklist.
function CategoryChoice({ name, categoryIds, onChange, vm }) {
  const chosen = new Set(categoryIds)
  const summary = vm.categoryOptions.filter((o) => chosen.has(o.value)).map((o) => o.label).join(', ') || 'None'
  return (
    <PopoverButton name={name} summary={summary}>
      <CheckboxOptionList options={vm.categoryOptions} selectedValues={categoryIds} onChange={onChange} />
    </PopoverButton>
  )
}

function BlockDetails({ block, label, pinDescriptions, vm }) {
  const categoryBlock = CATEGORY_BLOCKS[block.type]
  if (categoryBlock) {
    return (
      <>
        <p className="diagram-inspector-kind">{categoryBlock.kind}</p>
        <CategoryChoice name={categoryBlock.what} categoryIds={block.categoryIds} onChange={(ids) => vm.setCategories(block.id, ids)} vm={vm} />
        {/* Conditional: it applies only when the conditions connected to its "if" hold; otherwise
            items pass through it unchanged. */}
        <Switch name="Conditional" on={label.conditional} onChange={(on) => vm.setConditional(block.id, on)} />
      </>
    )
  }
  if (block.type === 'FILTER') {
    return (
      <>
        <p className="diagram-inspector-kind">Filter</p>
        <InspectorField name="Lets items through when" value={describeGate(block.signal, pinDescriptions)} />
      </>
    )
  }
  if (block.type === 'SELECT' && vm.selectGroupOf(block.id)) return <SelectDetails select={block} group={vm.selectGroupOf(block.id)} label={label} vm={vm} />
  if (block.type === 'SELECT') {
    // One whose tests aren't its own (read from conditions elsewhere too): shown, not edited.
    return (
      <>
        <p className="diagram-inspector-kind">Select</p>
        {label.subjectLabel && <InspectorField name="Chooses by" value={label.subjectLabel} />}
        {block.adds.map((row, i) => (
          <InspectorField key={row.id} name={describeGate(row.gate, pinDescriptions)} value={label.rows[i].categoryNames.join(', ')} />
        ))}
        <InspectorField name="Otherwise" value="Passes items on unchanged" />
        <SelectSwitches select={block} label={label} vm={vm} />
      </>
    )
  }
  return <p className="diagram-inspector-kind">{block.type}</p>
}

// What a condition (or group) is called, by what it does.
function conditionKind(signal) {
  if (signal.type === 'CONDITION_GROUP') return 'Condition group'
  if (signal.predicate?.type === 'COUNTED') return 'Counting condition'
  return 'Condition'
}

// Conditional: the Select is evaluated only when the conditions connected to its "if" hold; otherwise no
// test is, and items pass on through Otherwise. Separate outputs: one per test plus Otherwise; off, one
// output carrying every matched test's categories (and items unchanged when none matched).
function SelectSwitches({ select, label, vm }) {
  return (
    <>
      <Switch name="Conditional" on={label.conditional} onChange={(on) => vm.setConditional(select.id, on)} />
      <Switch name="Separate outputs" on={label.separateOutputs} onChange={(on) => vm.setSeparateOutputs(select.id, on)} />
    </>
  )
}

// A Select: the subject its tests read, and each test with the categories it adds -- every test that
// holds adds its categories, on its own row; when none does, Otherwise passes items on unchanged.
function SelectDetails({ select, group, label, vm }) {
  const conditionOf = (row) => group.conditions.find((c) => c.id === row.gate?.conditionOutputPinIds?.[0])
  return (
    <>
      <p className="diagram-inspector-kind">Select</p>
      <SubjectPicker
        schema={vm.schema}
        itemTypeId={vm.itemTypeId}
        subject={group.subject}
        counting={false}
        onChange={(subject) => vm.setConditionSubject(nodeIdOf({ signal: group }), subject)}
      />
      {select.adds.map((row, i) => {
        const condition = conditionOf(row)
        if (!condition) return null
        return (
          <ConditionEditor
            key={row.id}
            signal={group}
            condition={condition}
            heading={`Test ${i + 1}`}
            onRemove={select.adds.length > 1 ? () => vm.removeTestFromSelect(select.id, row.id) : null}
            vm={vm}
          >
            <CategoryChoice name="Adds" categoryIds={row.categoryIds} onChange={(ids) => vm.setRowCategories(row.id, ids)} vm={vm} />
          </ConditionEditor>
        )
      })}
      <Button variant="ghost-secondary" icon="plus" onClick={() => vm.addTestToSelect(select.id)}>
        Add test
      </Button>
      <InspectorField name="Otherwise" value="Passes items on unchanged" />
      <SelectSwitches select={select} label={label} vm={vm} />
    </>
  )
}

// One condition's test, in a condition (or group, or Select): what it reads, under the item itself
// (one of the item's properties, a linked item, a state), and the test. heading/onRemove: a group's
// or Select's numbering, and its remove button (none when it's the last). children: more of it, after.
function ConditionEditor({ signal, condition, heading, onRemove, vm, children }) {
  const itself = !subjectOf(signal) || subjectOf(signal).type === 'SELF'
  return (
    <condition-test>
      {heading && (
        <condition-test-header>
          <span>{heading}</span>
          {onRemove && <IconButton icon="trash" label={`Remove ${heading.toLowerCase()}`} onClick={onRemove} />}
        </condition-test-header>
      )}
      {itself && (
        <SubjectPicker
          name="Reads"
          schema={vm.schema}
          itemTypeId={vm.itemTypeId}
          subject={condition.predicate?.subject ?? null}
          counting={false}
          itselfAllowed={false}
          onChange={(subject) => vm.setTestSubject(signal, condition, subject)}
        />
      )}
      <TestPicker
        name="Test"
        tests={vm.testsOf(signal, condition)}
        end={subjectEnd(vm.schema, vm.itemTypeId, vm.testSubjectOf(signal, condition))}
        predicate={condition.predicate}
        onChange={(predicate, key) => vm.setConditionTest(condition.id, predicate, key && `${condition.id}-${key}`)}
      />
      {children}
    </condition-test>
  )
}

const QUANTITIES = [
  { value: 'ALL', label: 'all' },
  { value: 'ANY', label: 'any' },
  { value: 'NONE', label: 'none' },
]

// A condition's test at path within its whole test (see pipelineDraft's predicateAt): a single test,
// which can be moved into a group of its own, or a group -- all, any or none of its tests, each one
// of these again. context: what a test reads unless it reads its own. onRemove: its group's remove
// button (none when it's the group's last test).
// scope: within a counting condition, the items or links it counts ({ items, start }: their chain from the pipeline's
// item, and what each is -- see SubjectPicker's start), which this test's subject and context are relative to; null
// elsewhere.
function TestEditor({ condition, path, context, scope = null, onRemove, vm }) {
  const predicate = predicateAt(condition.predicate, path)
  const trash = onRemove && <IconButton icon="trash" label="Remove test" onClick={onRemove} />
  if (predicate?.type === 'TOTALITY') {
    const tests = predicate.subPredicates
    const inner = predicate.subject ?? context
    return (
      <test-section>
        <test-section-header>
          <span className="input-control-name">Test</span>
          <PopoverButton summary={QUANTITIES.find((q) => q.value === predicate.quantity)?.label}>
            {({ close }) => (
              <OptionList
                options={QUANTITIES}
                value={predicate.quantity}
                onChange={(quantity) => {
                  vm.setQuantityAt(condition.id, path, quantity)
                  close()
                }}
              />
            )}
          </PopoverButton>
          {trash}
        </test-section-header>
        {tests.map((_, i) => (
          <TestEditor
            key={[...path, i].join('.')}
            condition={condition}
            path={[...path, i]}
            context={inner}
            scope={scope}
            onRemove={tests.length > 1 ? () => vm.removeTestAt(condition.id, path, i) : null}
            vm={vm}
          />
        ))}
        <test-section-actions>
          <Button variant="ghost-secondary" icon="plus" onClick={() => vm.addTestAt(condition.id, path)}>
            Add test
          </Button>
          {tests.length === 1 && (
            <Button variant="ghost-secondary" onClick={() => vm.ungroupTestAt(condition.id, path)}>
              Ungroup
            </Button>
          )}
        </test-section-actions>
      </test-section>
    )
  }
  // Reads only under an item itself (the condition's, or each counted one): otherwise every test reads what the
  // condition does.
  const itself = !context || context.type === 'SELF'
  return (
    <test-section>
      {/* At the top right, in line with the section's first field. */}
      {trash && <test-section-remove>{trash}</test-section-remove>}
      {itself && (
        <SubjectPicker
          name="Reads"
          schema={vm.schema}
          itemTypeId={vm.itemTypeId}
          start={scope?.start ?? null}
          subject={predicate?.subject ?? null}
          counting={false}
          itselfAllowed={false}
          onChange={(subject) => vm.setTestSubjectAt(condition, path, context, subject, scope)}
        />
      )}
      <TestPicker
        name="Test"
        tests={vm.testsOfPredicate(predicate, context, scope)}
        end={subjectEnd(vm.schema, vm.itemTypeId, within(scope?.items ?? null, predicate?.subject ?? context))}
        predicate={predicate}
        onChange={(p, key) => vm.setTestAt(condition.id, path, p, key && `${condition.id}-${path.join('.')}-${key}`)}
      />
      <Button variant="ghost-secondary" onClick={() => vm.groupTestAt(condition.id, path)}>
        Move to group
      </Button>
    </test-section>
  )
}

// A counting condition, once it reads a link to several items: how many of them must pass (and n, where it takes
// one), and its test of each item -- relative to that item.
function CountingEditor({ condition, vm }) {
  const counted = condition.predicate
  const quantifier = countQuantifierOf(counted)
  const choice = COUNT_QUANTIFIERS.find((q) => q.value === quantifier?.value)
  const { items, tail } = countedScope(counted.subject)
  const end = subjectEnd(vm.schema, vm.itemTypeId, items)
  if (end.kind !== 'item' && end.kind !== 'link') return null
  // Each counted item, or link, is what its test's Reads starts from.
  const scope = { items, start: end.kind === 'link' ? { kind: 'link', link: end.link } : { kind: 'item', itemTypeId: end.itemTypeId } }
  return (
    <>
      <test-section>
        <test-section-header>
          <span className="input-control-name">How many</span>
          <PopoverButton summary={choice?.label ?? 'Choose…'}>
            {({ close }) => (
              <OptionList
                options={COUNT_QUANTIFIERS}
                value={quantifier?.value ?? null}
                onChange={(value) => {
                  vm.setCountQuantifier(condition.id, value, quantifier?.n ?? 1)
                  close()
                }}
              />
            )}
          </PopoverButton>
        </test-section-header>
        {choice?.withN && (
          <NumberField whole label="How many" value={quantifier.n} onChange={(n) => vm.setCountQuantifier(condition.id, choice.value, n, `${condition.id}-count`)} />
        )}
      </test-section>
      <TestEditor condition={condition} path={[0]} context={tail} scope={scope} vm={vm} />
    </>
  )
}

function SignalDetails({ signal, nodeId, vm }) {
  const isGroup = signal.type === 'CONDITION_GROUP'
  const conditions = isGroup ? signal.conditions : [signal]
  return (
    <>
      <p className="diagram-inspector-kind">{conditionKind(signal)}</p>
      <Switch name="Otherwise" on={Boolean(signal.otherwiseId)} onChange={(on) => vm.setOtherwise(nodeId, on)} />
      <SubjectPicker
        schema={vm.schema}
        itemTypeId={vm.itemTypeId}
        subject={subjectOf(signal)}
        counting={signal.predicate?.type === 'COUNTED'}
        onChange={(subject) => vm.setConditionSubject(nodeId, subject)}
      />
      {conditions.map((c, i) => {
        if (c.predicate?.type === 'COUNTED') return <CountingEditor key={c.id} condition={c} vm={vm} />
        // A lone condition's test, which can become a group of tests (a group's or Select's rows are
        // a test each).
        if (!isGroup) return <TestEditor key={c.id} condition={c} path={[]} context={subjectOf(signal)} vm={vm} />
        return (
          <ConditionEditor
            key={c.id}
            signal={signal}
            condition={c}
            heading={`Condition ${i + 1}`}
            onRemove={conditions.length > 1 ? () => vm.removeConditionFromGroup(nodeId, c.id) : null}
            vm={vm}
          />
        )
      })}
      {isGroup && (
        <Button variant="ghost-secondary" icon="plus" onClick={() => vm.addConditionToGroup(nodeId)}>
          Add condition
        </Button>
      )}
    </>
  )
}

function PseudoDetails({ kind }) {
  return (
    <>
      <p className="diagram-inspector-kind">{kind === 'START' ? 'Start' : 'End'}</p>
      <p className="diagram-inspector-note">
        {kind === 'START'
          ? 'Where an item begins its way through the decision, with no categories.'
          : 'The categories an item arrives here with are the ones it gets.'}
      </p>
    </>
  )
}

// What a carrier pin (or gate) belongs to, in words: Start, End, a block's kind, or a <select> row's
// condition.
function pinOwnerName(pipeline, vm, id) {
  if (id === pipeline.start.id) return 'Start'
  if (id === pipeline.end.id) return 'End'
  const block = pipeline.carrierBlocks.find((b) => b.id === id)
  if (block) return vm.blocks.get(block.id)?.title ?? block.type
  for (const select of pipeline.carrierBlocks.filter((b) => b.type === 'SELECT')) {
    const row = select.adds.find((r) => r.id === id)
    if (row) return `Select row: ${describeGate(row.gate, vm.pinDescriptions)}`
  }
  return 'Unknown'
}

function ConnectionDetails({ edge, pipeline, vm }) {
  if (edge.outputPinId) {
    return (
      <>
        <p className="diagram-inspector-kind">Carrier connection</p>
        <InspectorField name="From" value={pinOwnerName(pipeline, vm, edge.outputPinId)} />
        <InspectorField name="To" value={pinOwnerName(pipeline, vm, edge.targetId)} />
      </>
    )
  }
  return (
    <>
      <p className="diagram-inspector-kind">Condition connection</p>
      <InspectorField name="Condition" value={vm.pinDescriptions.get(edge.pinId)} />
      <InspectorField name="Read by" value={pinOwnerName(pipeline, vm, edge.ownerId)} />
    </>
  )
}

// The selected node's (or connection's) details, in the pipeline editor's Details panel -- an Add,
// Remove or Set block's categories can be chosen; the rest is read-only for now -- and what it still needs before it can be saved. vm: the editor's view model (useCategoryPipelineViewModel).
function CategoryPipelineInspector({ pipeline, vm, panel }) {
  const nodeId = vm.selection?.kind === 'node' ? vm.selection.id : null
  let details = null
  if (nodeId === pipeline.start.id) details = <PseudoDetails kind="START" />
  else if (nodeId === pipeline.end.id) details = <PseudoDetails kind="END" />
  else if (nodeId) {
    const block = pipeline.carrierBlocks.find((b) => b.id === nodeId)
    const signalNode = vm.layout.signalNodes.find((n) => n.id === nodeId)
    if (block) details = <BlockDetails block={block} label={vm.blocks.get(block.id)} pinDescriptions={vm.pinDescriptions} vm={vm} />
    else if (signalNode) details = <SignalDetails signal={signalNode.signal} nodeId={nodeId} vm={vm} />
  }
  if (vm.selection?.kind === 'edge') {
    const edge = [...vm.layout.edges, ...vm.layout.signalEdges].find((e) => e.key === vm.selection.id)
    if (edge) details = <ConnectionDetails edge={edge} pipeline={pipeline} vm={vm} />
  }
  const problems = (nodeId && vm.problems.get(nodeId)) ?? []
  return (
    <DiagramInspector panel={panel} emptyText="Select a block or connection to see its details.">
      {details && (
        <>
          {details}
          {problems.map((problem) => (
            <p key={problem} className="diagram-inspector-problem">
              {problem}
            </p>
          ))}
        </>
      )}
    </DiagramInspector>
  )
}

export default CategoryPipelineInspector
