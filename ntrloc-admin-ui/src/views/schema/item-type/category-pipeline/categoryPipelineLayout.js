/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Layout for a pipeline diagram: the pipeline, its saved positions, category names and condition text in; node rects
// and edge points out. No React or DOM. Saved positions are used as they are; the rank-based placement is only for a
// pipeline with none. Text is resolved by the caller.

const PSEUDO_DIAMETER = 32
const RANK_GAP = 90
const SIBLING_GAP = 28
/**
 * How far an orthogonal edge travels horizontally out of its source (or into its target) before it's allowed to turn --
 * see orthogonalPath.
 */
const EDGE_STUB = 20
/**
 * Margin around the whole diagram's own content -- the View fits/zooms the diagram to its display area via the SVG's
 * viewBox (see CategoryPipelineView.jsx), so this is the only padding that ends up visible around the edges once that
 * scaling happens.
 */
const PADDING = 30
// The standard ~10px breathing room this diagram gives every port and every piece of block content
// -- one number, reused everywhere something needs padding, rather than each spot inventing its own.
const STANDARD_PADDING = 10
const PIN_DIAMETER = 14
// A carrier block's single-port side strip width: the pin itself, plus STANDARD_PADDING on each
// side -- exported so the View draws its pins at exactly the same offset this module uses to attach
// edges, rather than two places needing to agree by coincidence. See CategoryPipelineView.jsx's own
// comment on when a port gets a side strip at all.
export const STRIP_WIDTH = PIN_DIAMETER + 2 * STANDARD_PADDING

/** A carrier block's bands: a title over a body; pins attach to the body's middle. */
export const TITLE_AREA_HEIGHT = 24
export const CONTENT_TOP_GAP = 6
export const CHIP_LINE_HEIGHT = 14
export const CHIP_PADDING_Y = 8
export const CHIP_PADDING_X = STANDARD_PADDING
export const CHIP_GAP = 6
export const BOTTOM_PADDING = STANDARD_PADDING
/**
 * The space kept clear above and below a block's pins, however little else its body holds -- an empty block's included.
 * PORT_HEIGHT is the tallest pin drawn: a block's input arrow (see CategoryPipelineView.jsx's PIN_ARROW_HALF_HEIGHT).
 */
const PIN_CLEARANCE = 10
const PORT_HEIGHT = 16
const MIN_PORT_BODY_HEIGHT = PORT_HEIGHT + 2 * PIN_CLEARANCE
/**
 * Breathing room between a category chip's own edge and the body's strip dividers on either side -- applied in both
 * nodeDimensions (reserving the space) and chipLayout (actually inset by it), so a chip never renders flush against a
 * divider.
 */
export const BODY_SIDE_MARGIN = STANDARD_PADDING
/**
 * A block never shrinks below this even with a short category name or a short title like "Filter" -- keeps the shape
 * legibly a "block" rather than collapsing to a sliver.
 */
const MIN_BODY_WIDTH = 90
/**
 * The header icons, reserved on both sides whether editing or not, so nodes don't resize and the title stays centred.
 */
const HEADER_ICON_SIZE = 14
// One icon's own footprint from whichever edge it sits at: the standard inset, plus the icon itself
// -- each side of the header holds exactly one icon now (edit left, delete right), not two sharing
// one side, so there's no second icon's own width/gap to add here the way there used to be.
const HEADER_ICON_SIDE_RESERVE = STANDARD_PADDING + HEADER_ICON_SIZE
/**
 * The closest a centered title is ever allowed to come to either icon -- titleCandidateWidth below adds this (doubled,
 * same reasoning as HEADER_ICON_SIDE_RESERVE's own comment) on top of the icons' own footprint, so a title's own
 * measured width alone never has to butt right up against either one.
 */
const HEADER_LABEL_ICON_GAP = 10
/**
 * A <select> row's own vertical padding, and the floor every row (even an empty "(Otherwise)" one) stays above -- same
 * role as STRIP_WIDTH/BODY_SIDE_MARGIN above, just for rows instead of the whole block. See selectRowLayout.
 */
const ROW_PADDING_Y = STANDARD_PADDING
const ROW_MIN_HEIGHT = PIN_DIAMETER + 2 * STANDARD_PADDING
/**
 * A subject/predicate chip's own height -- the same as a category chip's (see chipLayout), just auto-width instead of
 * stretched to fill a shared strip (see textChip).
 */
const TEXT_CHIP_HEIGHT = CHIP_LINE_HEIGHT + CHIP_PADDING_Y
const TEXT_CHIP_GAP = CHIP_GAP
/** The gap between a predicate box's stacked parts. */
const BOX_CONTENT_GAP = 10
/**
 * A predicate box's own label is one line of text, same height as a chip's own line (see CHIP_LINE_HEIGHT) -- the
 * header band is just that line plus one BOX_CONTENT_GAP before whatever comes next, not a full chip-sized row.
 */
const BOX_LABEL_HEIGHT = CHIP_LINE_HEIGHT
const BOX_HEADER_HEIGHT = BOX_LABEL_HEIGHT + BOX_CONTENT_GAP
/**
 * The gap between a <select> row's own criteria (predicate) column and its category column -- wider than the ordinary
 * CHIP_GAP rhythm everything else uses, so the two columns read as clearly separate "cells" rather than crowding each
 * other the way a plain content gap would.
 */
const CRITERIA_RIGHT_MARGIN = 30

/**
 * No wrapping -- a category chip is always exactly one line, sized to its own name; the block grows to fit whichever
 * category name is longest, rather than the other way around (see the design discussion this was built from).
 */
export function estimateLabelWidth(text) {
  return Math.max(16, (text?.length ?? 0) * 6.2)
}

/** Room for Start's and End's labels, outside their shapes. */
export const PSEUDO_LABEL_GAP = 10
const START_LABEL_OVERHANG = estimateLabelWidth('start') + PSEUDO_LABEL_GAP
const END_LABEL_OVERHANG = estimateLabelWidth('end') + PSEUDO_LABEL_GAP

/** How far short of End's circle an edge stops, so its arrowhead's tip lands on the circle. */
const PSEUDO_INPUT_ARROW_GAP = 3

/**
 * A bit more generous than estimateLabelWidth's own flat per-character estimate -- the longer subject/predicate phrases
 * this chip renders (e.g. "Approval status = APPROVED") compound that estimate's own imprecision enough to visibly
 * overflow the chip's rounded rect without it.
 */
function textChipWidth(text) {
  return estimateLabelWidth(text) * 1.1 + 2 * CHIP_PADDING_X
}

/** A subject, predicate or test chip, sized to its text; x is its left edge. */
function textChip(kind, text, x, y) {
  return { kind, text, x, y, width: textChipWidth(text), height: TEXT_CHIP_HEIGHT }
}

// A condition's test, as one pill: what the test reads (only when it reads something of its own, not
// the condition's subject), then the test itself in bold -- "firstName is not null". Measured in the
// pill's own font (11px, see CategoryPipelineView.css) where there's a browser to measure with; a
// character-count estimate runs wide on longer text.
function testPillWidth(test) {
  const lead = test.lead ? `${test.lead} ` : ''
  const leadWidth = measureText(lead, false)
  const textWidth = measureText(test.text, true)
  if (leadWidth === null || textWidth === null) return textChipWidth(lead + test.text) + estimateLabelWidth(test.text) * 0.1
  return leadWidth + textWidth + 2 * CHIP_PADDING_X
}

let measuring = null
/** Text's width at the diagram's 11px, in the page's own font; null with no canvas (e.g. under Node). */
function measureText(text, bold) {
  if (measuring === null) {
    const context = typeof document === 'undefined' ? null : document.createElement('canvas').getContext('2d')
    measuring = context ? { context, family: getComputedStyle(document.body).fontFamily } : false
  }
  if (!measuring) return null
  measuring.context.font = `${bold ? '700 ' : ''}11px ${measuring.family}`
  return measuring.context.measureText(text).width
}

function isPseudo(node) {
  return node.type === 'START' || node.type === 'END'
}

/** Where a node's delete icon goes, or null when not editable. */
function headerIcons(rect, editable) {
  if (!editable) return null
  const y = rect.y + (TITLE_AREA_HEIGHT - HEADER_ICON_SIZE) / 2
  return { delete: { x: rect.x + rect.width - STANDARD_PADDING - HEADER_ICON_SIZE, y, size: HEADER_ICON_SIZE } }
}

/**
 * The body band's own vertical center -- everything below the header rule, where ports/pins and category chips live.
 * Exported so the View's pins and this module's edge attachment agree on exactly the same y, rather than two formulas
 * that happen to match.
 */
export function bodyMidY(rect) {
  return rect.y + TITLE_AREA_HEIGHT + (rect.height - TITLE_AREA_HEIGHT) / 2
}

/** The width a title needs: room for an icon on each side, as it's centred on the whole block. */
function titleCandidateWidth(title) {
  return estimateLabelWidth(title) + 2 * (HEADER_ICON_SIDE_RESERVE + HEADER_LABEL_ICON_GAP)
}

function bodyWidth(label) {
  const chipWidest = Math.max(0, ...label.categoryNames.map((n) => estimateLabelWidth(n) + 2 * CHIP_PADDING_X))
  const chipWidth = chipWidest + 2 * BODY_SIDE_MARGIN
  return Math.max(titleCandidateWidth(label.title), chipWidth, MIN_BODY_WIDTH)
}

/** A select row's height: its category chips (Otherwise has a line of text); a branch caption adds only width. */
function rowContentHeight(row) {
  if (row.otherwise) return CHIP_LINE_HEIGHT
  const chipHeight = CHIP_LINE_HEIGHT + CHIP_PADDING_Y
  return row.categoryNames.length * chipHeight + CHIP_GAP * Math.max(0, row.categoryNames.length - 1)
}

function rowHeight(row) {
  return Math.max(ROW_MIN_HEIGHT, rowContentHeight(row) + 2 * ROW_PADDING_Y)
}

/**
 * The width every select row's branch caption reserves, like a table column, so the rows' category chips line up; 0
 * with none.
 */
function predicateColumnWidth(rows) {
  return Math.max(0, ...rows.map((row) => (row.conditionLabel ? testPillWidth(row.conditionLabel) : 0)))
}

function rowRequiredWidth(row, predicateColWidth) {
  const categoryWidth = Math.max(0, ...row.categoryNames.map((n) => estimateLabelWidth(n) + 2 * CHIP_PADDING_X))
  return predicateColWidth > 0 ? predicateColWidth + CRITERIA_RIGHT_MARGIN + categoryWidth : categoryWidth
}

function selectBodyWidth(rows, title, subjectLabel) {
  const predicateColWidth = predicateColumnWidth(rows)
  const contentWidest = Math.max(
    subjectLabel ? textChipWidth(subjectLabel) : 0,
    ...rows.map((row) => (row.otherwise ? 0 : rowRequiredWidth(row, predicateColWidth))),
    estimateLabelWidth('(Otherwise)'),
    0,
  )
  const contentWidth = contentWidest + 2 * BODY_SIDE_MARGIN
  return Math.max(titleCandidateWidth(title), contentWidth, MIN_BODY_WIDTH)
}

/**
 * The gap a subject pill (e.g. "property: owner") header reserves above the rows it precedes -- one chip's own height
 * plus the breathing room on either side of it, the same amount selectRowLayout actually uses to push its rows down by.
 */
function propertyHeaderHeight(subjectLabel) {
  return subjectLabel ? CONTENT_TOP_GAP + TEXT_CHIP_HEIGHT + TEXT_CHIP_GAP : 0
}

function selectHeight(rows, subjectLabel) {
  return TITLE_AREA_HEIGHT + propertyHeaderHeight(subjectLabel) + rows.reduce((sum, row) => sum + rowHeight(row), 0) + BOTTOM_PADDING
}

/** A filter's size: two inputs on the left, the output on the right, sized to its ports. */
function filterNodeDimensions(label) {
  const labelWidth = Math.max(estimateLabelWidth('input'), estimateLabelWidth('if'))
  const leftSectionWidth = STRIP_WIDTH + labelWidth + STANDARD_PADDING
  const portWidth = leftSectionWidth + STRIP_WIDTH
  // <filter> has nothing else (no category chips, no rows) that could otherwise end up wider than its
  // own title's requirement -- it's the one block type titleCandidateWidth alone usually decides
  // (see that function's own comment, and bodyWidth's).
  const width = Math.max(portWidth, titleCandidateWidth(label.title))
  // No separate BOTTOM_PADDING term here, unlike an ordinary block's chip stack -- each ROW_MIN_HEIGHT
  // row already bakes in its own 10px margin above *and* below its own pin (that's what centers the
  // pin within it), so the "if" row's own bottom margin already is the block's bottom margin. Adding
  // BOTTOM_PADDING on top of that doubled the space below the "if" pin for nothing.
  const height = TITLE_AREA_HEIGHT + 2 * ROW_MIN_HEIGHT
  return { width, height: Math.max(height, PSEUDO_DIAMETER) }
}

function nodeDimensions(node, blocks) {
  if (isPseudo(node)) return { width: PSEUDO_DIAMETER, height: PSEUDO_DIAMETER }
  const label = blocks.get(node.id)
  if (label?.isFilter) return filterNodeDimensions(label)
  if (label?.rows) {
    return {
      width: 2 * STRIP_WIDTH + selectBodyWidth(label.rows, label.title, label.subjectLabel),
      height: Math.max(selectHeight(label.rows, label.subjectLabel), PSEUDO_DIAMETER),
    }
  }
  const categoryNames = label?.categoryNames ?? []
  const chipHeight = CHIP_LINE_HEIGHT + CHIP_PADDING_Y
  const chipsHeight = categoryNames.length === 0 ? 0 : categoryNames.length * chipHeight + CHIP_GAP * (categoryNames.length - 1)
  const height = TITLE_AREA_HEIGHT + CONTENT_TOP_GAP + chipsHeight + BOTTOM_PADDING
  const width = 2 * STRIP_WIDTH + bodyWidth(label ?? { title: '', categoryNames: [] })
  // Room for its pins, clear above and below: one, or for a conditional block its input over its "if".
  const minHeight = TITLE_AREA_HEIGHT + (label?.conditional ? 2 : 1) * MIN_PORT_BODY_HEIGHT
  return { width, height: Math.max(height, minHeight, PSEUDO_DIAMETER) }
}

function allNodes(pipeline) {
  return [pipeline.start, ...pipeline.carrierBlocks, pipeline.end]
}

function gatesOf(block) {
  if (block.type === 'SELECT') return [block.gate, ...block.adds.map((add) => add.gate)]
  if (block.type === 'FILTER') return [block.signal]
  return [block.gate]
}

/** A condition node's id: a condition's own, or a group's first condition's, as a group has none. */
function signalNodeId(signal) {
  return signal.type === 'CONDITION_GROUP' ? `group-${signal.conditions[0].id}` : signal.id
}

/** Its conditions' pins, then its otherwise pin, if it has one. */
function signalPinIds(signal) {
  const pins = signal.type === 'CONDITION_GROUP' ? signal.conditions.map((c) => c.id) : [signal.id]
  return signal.otherwiseId ? [...pins, signal.otherwiseId] : pins
}

/**
 * The select a condition group is shown inside: the one whose rows are every reference to its pins. Otherwise the group
 * gets a node of its own.
 */
export function inlinedConditionGroupOwner(pipeline, signal) {
  if (signal.type !== 'CONDITION_GROUP') return null
  const pinIds = new Set(signalPinIds(signal))
  const reads = (gate) => (gate?.conditionOutputPinIds ?? []).some((id) => pinIds.has(id))
  let owner = null
  for (const block of pipeline.carrierBlocks) {
    const rowsRead = block.type === 'SELECT' && block.adds.some((add) => reads(add.gate))
    const otherwiseRead = block.type === 'SELECT' ? reads(block.gate) : gatesOf(block).some(reads)
    if (otherwiseRead) return null
    if (!rowsRead) continue
    if (owner !== null) return null
    owner = block.id
  }
  return owner
}

/**
 * The ConditionGroup a given block wholly owns (see inlinedConditionGroupOwner), if any -- what
 * CategoryPipelineViewModel's blockLabel uses to build a <select>'s own subject pill (e.g. "property: owner") header
 * and each row's branch caption.
 */
export function inlinedConditionGroupFor(pipeline, blockId) {
  return (pipeline.topLevelSignals ?? []).find((signal) => inlinedConditionGroupOwner(pipeline, signal) === blockId) ?? null
}

// Every topLevelSignal that gets its own standalone node -- i.e. every one except a ConditionGroup
// inlined into the one <select> that wholly owns it (see inlinedConditionGroupOwner). Carries the raw
// `signal` itself (not just id/title/pinIds) so CategoryPipelineViewModel can describe its text without
// this module -- deliberately schema-free -- needing to know how.
export function signalNodes(pipeline) {
  return (pipeline.topLevelSignals ?? [])
    .filter((signal) => inlinedConditionGroupOwner(pipeline, signal) === null)
    .map((signal) => ({
      id: signalNodeId(signal),
      title: signal.type === 'CONDITION_GROUP' ? 'Condition Group' : 'Condition',
      isGroup: signal.type === 'CONDITION_GROUP',
      pinIds: signalPinIds(signal),
      otherwiseId: signal.otherwiseId ?? null,
      signal,
    }))
}

/**
 * A predicate box's minimum width: its widest chip or child box, with a margin around each, since children are boxes
 * too.
 */
function predicateBoxMinWidth(box) {
  if (!box) return 0
  return Math.max(
    box.subjectText ? textChipWidth(box.subjectText) : 0,
    box.testText ? textChipWidth(box.testText) : 0,
    ...box.children.map((child) => (child.pill ? testPillWidth(child.pill) : predicateBoxMinWidth(child)) + 2 * BODY_SIDE_MARGIN),
    0,
  )
}

/**
 * A predicate box's height: header, subject chip, child boxes, then its test chip, which describes the result; gaps
 * only between parts.
 */
function predicateBoxHeight(box) {
  if (!box) return 0
  const pieceCount = (box.subjectText ? 1 : 0) + box.children.length + (box.testText ? 1 : 0)
  let height = BOX_HEADER_HEIGHT + Math.max(0, pieceCount - 1) * BOX_CONTENT_GAP
  if (box.subjectText) height += TEXT_CHIP_HEIGHT
  for (const child of box.children) height += child.pill ? TEXT_CHIP_HEIGHT : predicateBoxHeight(child)
  if (box.testText) height += TEXT_CHIP_HEIGHT
  return height + ROW_PADDING_Y
}

/**
 * A condition node's size from its description ({ subjectLabel, rowLabels } for a group, { subjectLabel, test | box }
 * for a condition; possibly absent), with a strip on the right only. The wider of the title's needs and the content's
 * wins.
 */
function signalNodeDimensions(node, description) {
  if (node.isGroup) {
    // Each row carries its own padding, the last one's included: no margin below it.
    const height = TITLE_AREA_HEIGHT + propertyHeaderHeight(description?.subjectLabel) + node.pinIds.length * ROW_MIN_HEIGHT
    const labelWidths = (description?.rowLabels ?? []).map((l) => (l ? testPillWidth(l) + CHIP_PADDING_X : 0))
    const contentWidest = Math.max(
      description?.subjectLabel ? textChipWidth(description.subjectLabel) : 0,
      ...labelWidths,
      0,
    )
    const contentWidth = contentWidest + 2 * BODY_SIDE_MARGIN
    const width = STRIP_WIDTH + Math.max(titleCandidateWidth(node.title), contentWidth, MIN_BODY_WIDTH)
    return { width, height }
  }
  // A bare condition: its subject's pill (if it reads anything but the item itself), over its test --
  // a pill, or a box for a counting / all-any-none test.
  const box = description?.box ?? null
  const test = description?.test ?? null
  const subjectLabel = description?.subjectLabel ?? null
  // The root box is itself a piece of content at the outer level, needing BODY_SIDE_MARGIN clear on
  // every side of its own content just like a nested box does within it -- see predicateBoxMinWidth.
  const boxMinWidth = box ? predicateBoxMinWidth(box) + 2 * BODY_SIDE_MARGIN : 0
  const boxWidth = boxMinWidth + 2 * BODY_SIDE_MARGIN
  const testWidth = test ? testPillWidth(test) + 2 * BODY_SIDE_MARGIN : 0
  const subjectWidth = subjectLabel ? textChipWidth(subjectLabel) + 2 * BODY_SIDE_MARGIN : 0
  const height = Math.max(
    TITLE_AREA_HEIGHT + CONTENT_TOP_GAP + conditionContentHeight(description) + BOTTOM_PADDING,
    TITLE_AREA_HEIGHT + ROW_MIN_HEIGHT + BOTTOM_PADDING,
  )
  const width = STRIP_WIDTH + Math.max(titleCandidateWidth(node.title), boxWidth, testWidth, subjectWidth, MIN_BODY_WIDTH)
  // Its otherwise pin, on a row of its own below.
  return { width, height: height + (node.otherwiseId ? ROW_MIN_HEIGHT : 0) }
}

/**
 * A condition group node's rows, one per condition with its pin and label, under an optional subject pill; otherwiseId,
 * the last pin, as an "(Otherwise)" row. editable only decides whether icons are drawn.
 */
export function signalRowLayout(rect, pinIds, description, editable, otherwiseId = null) {
  const headerBottom = rect.y + TITLE_AREA_HEIGHT
  const titleY = rect.y + TITLE_AREA_HEIGHT / 2 + 4
  // Centred on the whole box, which reads as centred.
  const centerX = rect.x + rect.width / 2
  let propertyChip = null
  if (description?.subjectLabel) {
    const text = description.subjectLabel
    const width = textChipWidth(text)
    propertyChip = { kind: 'subject', text, x: centerX - width / 2, y: headerBottom + CONTENT_TOP_GAP, width, height: TEXT_CHIP_HEIGHT }
  }
  const rowsTop = headerBottom + propertyHeaderHeight(description?.subjectLabel)
  const rows = pinIds.map((id, i) => {
    const top = rowsTop + i * ROW_MIN_HEIGHT
    if (id === otherwiseId) return { id, top, midY: top + ROW_MIN_HEIGHT / 2, labelY: top + ROW_MIN_HEIGHT / 2 + 4, otherwise: true, labelChip: null }
    // Each row's test as a pill, the same as a lone condition's (see testPillWidth).
    const label = description?.rowLabels?.[i] ?? null
    const labelChip = label
      ? { kind: 'test', lead: label.lead, text: label.text, incomplete: label.incomplete, strong: true, x: rect.x + CHIP_PADDING_X, y: top + (ROW_MIN_HEIGHT - TEXT_CHIP_HEIGHT) / 2, width: testPillWidth(label), height: TEXT_CHIP_HEIGHT }
      : null
    return { id, top, midY: top + ROW_MIN_HEIGHT / 2, labelChip }
  })
  return { centerX, titleY, headerBottom, propertyChip, rows, icons: headerIcons(rect, editable) }
}

/**
 * Places a predicate box at (x, y), width given by the outermost box, so nested boxes are inset frames: subject chip,
 * child boxes, then its test chip, centred.
 */
function placePredicateBox(box, x, y, width) {
  const rect = { x, y, width, height: predicateBoxHeight(box) }
  let cy = y + BOX_HEADER_HEIGHT
  let hasPriorPiece = false

  let subjectChip = null
  if (box.subjectText) {
    subjectChip = textChip('subject', box.subjectText, x + BODY_SIDE_MARGIN, cy)
    cy += TEXT_CHIP_HEIGHT
    hasPriorPiece = true
  }

  // Each child: a test's pill, centered, or a box of its own (a group within a group).
  const childWidth = width - 2 * BODY_SIDE_MARGIN
  const children = box.children.map((child) => {
    if (hasPriorPiece) cy += BOX_CONTENT_GAP
    hasPriorPiece = true
    if (child.pill) {
      const pillWidth = testPillWidth(child.pill)
      const chip = { kind: 'test', ...child.pill, strong: true, x: x + width / 2 - pillWidth / 2, y: cy, width: pillWidth, height: TEXT_CHIP_HEIGHT }
      cy += TEXT_CHIP_HEIGHT
      return { pill: chip }
    }
    const placed = placePredicateBox(child, x + BODY_SIDE_MARGIN, cy, childWidth)
    cy += placed.rect.height
    return placed
  })

  let testChip = null
  if (box.testText) {
    if (hasPriorPiece) cy += BOX_CONTENT_GAP
    const testWidth = textChipWidth(box.testText)
    testChip = textChip('test', box.testText, x + width / 2 - testWidth / 2, cy)
  }

  return { rect, label: box.label, labelY: y + BOX_LABEL_HEIGHT / 2 + 6, subjectChip, children, testChip }
}

/** A condition node's content height: its subject's pill, then its test's pill or box. */
function conditionContentHeight(description) {
  let testHeight = 0
  if (description?.test) testHeight = TEXT_CHIP_HEIGHT
  else if (description?.box) testHeight = predicateBoxHeight(description.box)
  const pieces = [description?.subjectLabel ? TEXT_CHIP_HEIGHT : 0, testHeight].filter(Boolean)
  return pieces.reduce((sum, h) => sum + h, 0) + Math.max(0, pieces.length - 1) * BOX_CONTENT_GAP
}

/** otherwise: it has an otherwise pin, on a row of its own across the bottom; the rest is laid out above it. */
export function signalConditionLayout(rect, description, editable, otherwise = false) {
  const otherwiseRow = otherwise
    ? { top: rect.y + rect.height - ROW_MIN_HEIGHT, midY: rect.y + rect.height - ROW_MIN_HEIGHT / 2, labelY: rect.y + rect.height - ROW_MIN_HEIGHT / 2 + 4 }
    : null
  const body = otherwiseRow ? { ...rect, height: rect.height - ROW_MIN_HEIGHT } : rect
  return { ...conditionBodyLayout(body, description, editable), otherwiseRow, icons: headerIcons(rect, editable) }
}

function conditionBodyLayout(rect, description, editable) {
  const headerBottom = rect.y + TITLE_AREA_HEIGHT
  const titleY = rect.y + TITLE_AREA_HEIGHT / 2 + 4
  const bodyRight = rect.x + rect.width - STRIP_WIDTH
  // Centered on the whole box -- see signalRowLayout's own comment on why this can't be
  // (rect.x + bodyRight) / 2 the way it used to be (a signal node's only strip is on the right, so
  // that formula reads as off-center against the box itself).
  const centerX = rect.x + rect.width / 2

  const subjectLabel = description?.subjectLabel ?? null
  // The pill and the box, as one stack centered in the body -- below the header, left of the pin strip.
  const contentHeight = conditionContentHeight(description)
  const contentTop = headerBottom + (rect.y + rect.height - headerBottom - contentHeight) / 2
  const bodyCenterX = (rect.x + bodyRight) / 2
  let subjectChip = null
  if (subjectLabel) {
    const width = textChipWidth(subjectLabel)
    subjectChip = { kind: 'subject', text: subjectLabel, x: bodyCenterX - width / 2, y: contentTop, width, height: TEXT_CHIP_HEIGHT }
  }
  let testChip = null
  if (description?.test) {
    const width = testPillWidth(description.test)
    const y = subjectChip ? contentTop + TEXT_CHIP_HEIGHT + BOX_CONTENT_GAP : contentTop
    const { lead, text, incomplete } = description.test
    testChip = { kind: 'test', lead, text, incomplete, strong: true, x: bodyCenterX - width / 2, y, width, height: TEXT_CHIP_HEIGHT }
  }
  let box = null
  if (description?.box) {
    const boxX = rect.x + BODY_SIDE_MARGIN
    const boxWidth = bodyRight - boxX - BODY_SIDE_MARGIN
    const boxTop = subjectChip ? contentTop + TEXT_CHIP_HEIGHT + BOX_CONTENT_GAP : contentTop
    box = placePredicateBox(description.box, boxX, boxTop, boxWidth)
  }

  return { centerX, titleY, headerBottom, subjectChip, testChip, box, pinY: bodyMidY(rect), icons: headerIcons(rect, editable) }
}

/**
 * An edge's route, horizontal at both ends: an S across when the target is to the right, with its vertical run's x
 * adjustable; otherwise a detour below both ends, its lane's y adjustable. bend: the saved override, or undefined.
 * Returns the points and the one draggable handle.
 */
export function orthogonalPath(from, to, bend) {
  const dx = to.x - from.x
  if (dx >= 2 * EDGE_STUB) {
    const midX = bend ?? from.x + dx / 2
    return {
      points: [from, { x: midX, y: from.y }, { x: midX, y: to.y }, to],
      handle: { x: midX, y: (from.y + to.y) / 2, axis: 'x' },
    }
  }
  const exitX = from.x + EDGE_STUB
  const entryX = to.x - EDGE_STUB
  const laneY = bend ?? Math.max(from.y, to.y) + EDGE_STUB
  return {
    points: [from, { x: exitX, y: from.y }, { x: exitX, y: laneY }, { x: entryX, y: laneY }, { x: entryX, y: to.y }, to],
    handle: { x: (exitX + entryX) / 2, y: laneY, axis: 'y' },
  }
}

// Longest-path rank from start, via carrier Routes only (never a signal gate -- gates are pulled,
// not pushed, so they carry no carrier-flow edge; see Route's own comment). A node unreachable from
// start (shouldn't happen in a valid pipeline, but drawn rather than dropped if it ever does) gets
// rank 0, same column as start.
function rankByLongestPath(pipeline) {
  const outEdges = new Map()
  for (const route of pipeline.routes) {
    outEdges.set(route.outputPinId, [...(outEdges.get(route.outputPinId) ?? []), ...route.inputPinIds])
  }
  // A select's rows are fed internally, so they're ranked with their select, or what they feed would fall to rank 0.
  const rowIdsBySelectId = new Map(
    pipeline.carrierBlocks.filter((b) => b.type === 'SELECT').map((b) => [b.id, b.adds.map((add) => add.id)]),
  )
  const rank = new Map([[pipeline.start.id, 0]])
  const queue = [pipeline.start.id]
  while (queue.length > 0) {
    const id = queue.shift()
    const r = rank.get(id)
    for (const rowId of rowIdsBySelectId.get(id) ?? []) {
      if (!rank.has(rowId) || rank.get(rowId) > r) {
        rank.set(rowId, r)
        queue.push(rowId)
      }
    }
    for (const nextId of outEdges.get(id) ?? []) {
      if (!rank.has(nextId) || rank.get(nextId) < r + 1) {
        rank.set(nextId, r + 1)
        queue.push(nextId)
      }
    }
  }
  return rank
}

/**
 * The pipeline's layout. positions: saved positions (an empty map if none). blocks: titles and category names.
 * signalDescriptions: condition node text. edgeBends: saved bends. Sizes always leave room for the edit icons.
 */
export function computeLayout(pipeline, positions, blocks, signalDescriptions = new Map(), edgeBends = new Map()) {
  const nodes = allNodes(pipeline)
  const rank = rankByLongestPath(pipeline)
  const { sortedRanks, dimsByNodeId, rankX } = computeColumns(nodes, rank, blocks)

  const { rects, ...carrierBounds } = layoutCarrierNodes(sortedRanks, dimsByNodeId, rankX, positions, pipeline)

  // Signal nodes have no Route to derive a rank from (see rankByLongestPath's own comment), so they
  // get one trailing column of their own, past every carrier rank -- stacked the same fallback way
  // as any other same-rank column, with a saved position overriding it exactly like a carrier
  // block's.
  const signalNodesList = signalNodes(pipeline)
  const bounds = layoutSignalNodes(signalNodesList, positions, signalDescriptions, rects, carrierBounds)

  const { outputPinPositions, inputPinPositions, gateAnchors } = computePinPositions(
    nodes,
    signalNodesList,
    rects,
    blocks,
    signalDescriptions,
  )

  const edges = computeRouteEdges(pipeline, outputPinPositions, inputPinPositions, edgeBends)
  const signalEdges = computeSignalEdges(pipeline, outputPinPositions, gateAnchors, edgeBends)

  return {
    rects,
    edges,
    signalNodes: signalNodesList,
    signalEdges,
    // Where each pin is: carrier outputs and condition pins by pin id, carrier inputs by block id, and
    // the gates conditions connect to by their block's (or <select> row's) id.
    outputPinPositions,
    inputPinPositions,
    gateAnchors,
    // minX/minY: the top-left corner of the diagram's own bounding box, PADDING clear of the
    // tightest content actually needs -- exported so the View's fit-zoom can center the viewport
    // over exactly this box instead of assuming it starts at (0, 0), which a saved position is
    // never guaranteed to produce (see layoutCarrierNodes' own comment on minX/minY).
    minX: bounds.minX - PADDING,
    minY: bounds.minY - PADDING,
    width: bounds.maxX - bounds.minX + 2 * PADDING,
    height: bounds.maxY - bounds.minY + 2 * PADDING,
  }
}

/**
 * Column X per rank is cumulative off the widest node in every prior rank -- fixed-width columns would either waste
 * space or clip a wide block, now that width is content-driven instead of a constant.
 */
function computeColumns(nodes, rank, blocks) {
  const byRank = new Map()
  for (const node of nodes) {
    const r = rank.get(node.id) ?? 0
    byRank.set(r, [...(byRank.get(r) ?? []), node])
  }
  const sortedRanks = [...byRank.entries()].sort((a, b) => a[0] - b[0])

  const dimsByNodeId = new Map(nodes.map((n) => [n.id, nodeDimensions(n, blocks)]))
  // Rank 0 is always exactly Start alone (nothing ever routes back into it -- see rankByLongestPath),
  // so bumping its own starting x to clear the "start" label's own overhang (see its own comment)
  // only ever affects Start's fallback position, never any other node's.
  const rankX = new Map([[sortedRanks[0]?.[0] ?? 0, Math.max(PADDING, START_LABEL_OVERHANG)]])
  for (let i = 1; i < sortedRanks.length; i++) {
    const [prevRank, prevNodes] = sortedRanks[i - 1]
    const [r] = sortedRanks[i]
    const prevMaxWidth = Math.max(...prevNodes.map((n) => dimsByNodeId.get(n.id).width))
    rankX.set(r, rankX.get(prevRank) + prevMaxWidth + RANK_GAP)
  }
  return { sortedRanks, dimsByNodeId, rankX }
}

/**
 * Places the carrier nodes, tracking the true minimum corner too: saved positions and Start's label can go left of or
 * above 0.
 */
function layoutCarrierNodes(sortedRanks, dimsByNodeId, rankX, positions, pipeline) {
  const rects = new Map()
  let minX = Infinity
  let minY = Infinity
  let maxX = 0
  let maxY = 0
  for (const [r, rankNodes] of sortedRanks) {
    let fallbackY = PADDING
    for (const node of rankNodes) {
      const { width, height } = dimsByNodeId.get(node.id)
      const saved = positions.get(node.id)
      const x = saved ? saved.x : rankX.get(r)
      const y = saved ? saved.y : fallbackY
      rects.set(node.id, { x, y, width, height })
      fallbackY = y + height + SIBLING_GAP
      minX = Math.min(minX, x)
      minY = Math.min(minY, y)
      maxX = Math.max(maxX, x + width)
      maxY = Math.max(maxY, y + height)
    }
  }
  // Start/End's own "start"/"end" labels overhang past their own rects -- on the left for Start, on
  // the right for End -- the only content in this diagram ever drawn outside its own node's rect,
  // whether that rect came from the fallback layout or an admin's own saved position.
  const startRect = rects.get(pipeline.start.id)
  minX = Math.min(minX, startRect.x - START_LABEL_OVERHANG)
  const endRect = rects.get(pipeline.end.id)
  maxX = Math.max(maxX, endRect.x + endRect.width + END_LABEL_OVERHANG)
  return { rects, minX, minY, maxX, maxY }
}

function layoutSignalNodes(signalNodesList, positions, signalDescriptions, rects, bounds) {
  let { minX, minY, maxX, maxY } = bounds
  const signalX = maxX + RANK_GAP
  let signalFallbackY = PADDING
  for (const node of signalNodesList) {
    const { width, height } = signalNodeDimensions(node, signalDescriptions.get(node.id))
    const saved = positions.get(node.id)
    const x = saved ? saved.x : signalX
    const y = saved ? saved.y : signalFallbackY
    rects.set(node.id, { x, y, width, height })
    signalFallbackY = y + height + SIBLING_GAP
    minX = Math.min(minX, x)
    minY = Math.min(minY, y)
    maxX = Math.max(maxX, x + width)
    maxY = Math.max(maxY, y + height)
  }
  return { minX, minY, maxX, maxY }
}

/** Where an edge leaves a node: a pseudostate's centre, or a block's output pin. */
function outputPoint(rect, node) {
  const y = isPseudo(node) ? rect.y + rect.height / 2 : bodyMidY(rect)
  return isPseudo(node) ? { x: rect.x + rect.width / 2, y } : { x: rect.x + rect.width - STRIP_WIDTH / 2, y }
}
/** Where an edge enters a node: a pseudostate's left edge, so the arrowhead shows, or a block's input pin. */
function inputPoint(rect, node) {
  const y = isPseudo(node) ? rect.y + rect.height / 2 : bodyMidY(rect)
  return isPseudo(node) ? { x: rect.x - PSEUDO_INPUT_ARROW_GAP, y } : { x: rect.x + STRIP_WIDTH / 2, y }
}

/**
 * Pin positions: outputs per pin (a select row each, a condition each), inputs per node, and gate anchors on the left
 * edge of each gate's owner, so reference edges enter horizontally.
 */
function computePinPositions(nodes, signalNodesList, rects, blocks, signalDescriptions) {
  const pins = { outputPinPositions: new Map(), inputPinPositions: new Map(), gateAnchors: new Map() }
  for (const node of nodes) {
    placeCarrierNodePins(node, rects.get(node.id), blocks.get(node.id), pins)
  }
  for (const node of signalNodesList) {
    placeSignalNodePins(node, rects.get(node.id), signalDescriptions.get(node.id), pins.outputPinPositions)
  }
  return pins
}

function placeCarrierNodePins(node, rect, label, { outputPinPositions, inputPinPositions, gateAnchors }) {
  if (label?.isFilter) {
    const { input, ifPort } = filterPortLayout(rect)
    inputPinPositions.set(node.id, input)
    gateAnchors.set(node.id, ifPort)
    outputPinPositions.set(node.id, outputPoint(rect, node))
  } else if (label?.rows) {
    placeSelectPins(node, rect, label, { outputPinPositions, inputPinPositions, gateAnchors })
  } else if (label?.conditional) {
    const { input, ifPort } = conditionalPortLayout(rect)
    inputPinPositions.set(node.id, input)
    gateAnchors.set(node.id, ifPort)
    outputPinPositions.set(node.id, outputPoint(rect, node))
  } else {
    // An unconditional block has no "if": nothing to connect a condition to.
    inputPinPositions.set(node.id, inputPoint(rect, node))
    outputPinPositions.set(node.id, outputPoint(rect, node))
  }
}

/**
 * A Select: its input (over its "if" when conditional), and one output for the block or one per row, each row with its
 * gate.
 */
function placeSelectPins(node, rect, label, { outputPinPositions, inputPinPositions, gateAnchors }) {
  if (label.conditional) {
    const { input, ifPort } = conditionalPortLayout(rect)
    inputPinPositions.set(node.id, input)
    gateAnchors.set(node.id, ifPort)
  } else {
    inputPinPositions.set(node.id, inputPoint(rect, node))
  }
  const { rows } = selectRowLayout(rect, label.rows, label.subjectLabel)
  if (!label.separateOutputs) outputPinPositions.set(node.id, outputPoint(rect, node))
  for (const row of rows) {
    if (label.separateOutputs) outputPinPositions.set(row.id, { x: rect.x + rect.width - STRIP_WIDTH / 2, y: row.midY })
    // (Otherwise) has no gate: it passes items on when no row matched.
    if (!row.otherwise) gateAnchors.set(row.id, { x: rect.x + STRIP_WIDTH, y: row.midY })
  }
}

function placeSignalNodePins(node, rect, description, outputPinPositions) {
  const pinX = rect.x + rect.width - STRIP_WIDTH / 2
  if (node.isGroup) {
    for (const row of signalRowLayout(rect, node.pinIds, description, false, node.otherwiseId).rows) {
      outputPinPositions.set(row.id, { x: pinX, y: row.midY })
    }
  } else {
    const layout = signalConditionLayout(rect, description, false, Boolean(node.otherwiseId))
    outputPinPositions.set(node.pinIds[0], { x: pinX, y: layout.pinY })
    if (layout.otherwiseRow) outputPinPositions.set(node.otherwiseId, { x: pinX, y: layout.otherwiseRow.midY })
  }
}

function computeRouteEdges(pipeline, outputPinPositions, inputPinPositions, edgeBends) {
  const edges = []
  for (const route of pipeline.routes) {
    const from = outputPinPositions.get(route.outputPinId)
    if (!from) continue
    for (const targetId of route.inputPinIds) {
      const to = inputPinPositions.get(targetId)
      if (!to) continue
      const key = `${route.outputPinId}->${targetId}`
      edges.push({ key, outputPinId: route.outputPinId, targetId, ...orthogonalPath(from, to, edgeBends.get(key)) })
    }
  }
  return edges
}

/** Reference edges from each condition pin to every gate reading it; pins of an inlined group are skipped. */
function computeSignalEdges(pipeline, outputPinPositions, gateAnchors, edgeBends) {
  const signalEdges = []
  function addGateEdges(gate, ownerId) {
    if (!gate) return
    const to = gateAnchors.get(ownerId)
    if (!to) return
    for (const pinId of gate.conditionOutputPinIds ?? []) {
      const from = outputPinPositions.get(pinId)
      if (!from) continue
      const key = `signal:${pinId}=>${ownerId}`
      signalEdges.push({ key, pinId, ownerId, ...orthogonalPath(from, to, edgeBends.get(key)) })
    }
  }
  for (const block of pipeline.carrierBlocks) {
    if (block.type === 'SELECT') {
      addGateEdges(block.gate, block.id)
      for (const add of block.adds) addGateEdges(add.gate, add.id)
    } else if (block.type === 'FILTER') {
      addGateEdges(block.signal, block.id)
    } else {
      addGateEdges(block.gate, block.id)
    }
  }
  return signalEdges
}

/**
 * Where a block's title and category chips go, kept with the sizing so they agree. editable only decides whether icons
 * are drawn.
 */
export function chipLayout(rect, categoryNames, editable) {
  const bodyX = rect.x + STRIP_WIDTH
  const bodyWidthPx = rect.width - 2 * STRIP_WIDTH
  // A chip is inset from the body's own strip dividers by BODY_SIDE_MARGIN on each side -- the
  // space nodeDimensions reserved for this, actually applied here rather than left as unused slack.
  const chipX = bodyX + BODY_SIDE_MARGIN
  const chipWidth = bodyWidthPx - 2 * BODY_SIDE_MARGIN
  const headerBottom = rect.y + TITLE_AREA_HEIGHT
  const titleY = rect.y + TITLE_AREA_HEIGHT / 2 + 4
  const chipHeight = CHIP_LINE_HEIGHT + CHIP_PADDING_Y
  const chipsHeight = categoryNames.length === 0 ? 0 : categoryNames.length * chipHeight + CHIP_GAP * (categoryNames.length - 1)
  // nodeDimensions reserves CONTENT_TOP_GAP + BOTTOM_PADDING of vertical space around the chip stack
  // in total (that's exactly what's left over between the body band's own height and chipsHeight) --
  // centered here rather than split as a fixed 6px-above/10px-below, which read as an inconsistent
  // margin once there was only a single chip to notice it against.
  const bodyHeight = rect.y + rect.height - headerBottom
  let y = headerBottom + (bodyHeight - chipsHeight) / 2
  const chips = categoryNames.map((name) => {
    const chip = { x: chipX, y, width: chipWidth, height: chipHeight, name }
    y += chipHeight + CHIP_GAP
    return chip
  })
  return { centerX: bodyX + bodyWidthPx / 2, titleY, headerBottom, chips, icons: headerIcons(rect, editable) }
}

/** A filter's ports: "input" and "if" stacked on the left, "if" being where reference edges land. */
export function filterPortLayout(rect, editable) {
  const headerBottom = rect.y + TITLE_AREA_HEIGHT
  const titleY = rect.y + TITLE_AREA_HEIGHT / 2 + 4
  const rightStripX = rect.x + rect.width - STRIP_WIDTH
  // Full-width centering -- see chipLayout's own comment (the same reasoning applies here: a
  // <filter>'s own width always already has enough room for the title to center without reaching
  // the icons, via titleCandidateWidth in filterNodeDimensions).
  const centerX = (rect.x + STRIP_WIDTH + rightStripX) / 2
  const inputTop = headerBottom
  const ifTop = headerBottom + ROW_MIN_HEIGHT
  return {
    centerX,
    titleY,
    headerBottom,
    icons: headerIcons(rect, editable),
    input: {
      x: rect.x + STRIP_WIDTH / 2,
      y: inputTop + ROW_MIN_HEIGHT / 2,
      labelX: rect.x + STRIP_WIDTH,
      labelY: inputTop + ROW_MIN_HEIGHT / 2 + 4,
    },
    ifPort: {
      x: rect.x + STRIP_WIDTH / 2,
      y: ifTop + ROW_MIN_HEIGHT / 2,
      labelX: rect.x + STRIP_WIDTH,
      labelY: ifTop + ROW_MIN_HEIGHT / 2 + 4,
      top: ifTop,
    },
  }
}

/**
 * A conditional Add/Remove/Set block's input strip, split in two: its carrier input in the upper half, its "if" (where
 * conditions connect) in the lower.
 */
export function conditionalPortLayout(rect) {
  const headerBottom = rect.y + TITLE_AREA_HEIGHT
  const midY = (headerBottom + rect.y + rect.height) / 2
  const x = rect.x + STRIP_WIDTH / 2
  return { dividerY: midY, input: { x, y: (headerBottom + midY) / 2 }, ifPort: { x, y: (midY + rect.y + rect.height) / 2 } }
}

/** Where a select's rows go, each with its chips, divider and output pin, under an optional subject pill. */
export function selectRowLayout(rect, rows, subjectLabel, editable) {
  const bodyX = rect.x + STRIP_WIDTH
  const bodyWidthPx = rect.width - 2 * STRIP_WIDTH
  const chipX = bodyX + BODY_SIDE_MARGIN
  const centerX = bodyX + bodyWidthPx / 2
  const headerBottom = rect.y + TITLE_AREA_HEIGHT
  const titleY = rect.y + TITLE_AREA_HEIGHT / 2 + 4
  const chipHeight = CHIP_LINE_HEIGHT + CHIP_PADDING_Y
  let propertyChip = null
  if (subjectLabel) {
    const text = subjectLabel
    const width = textChipWidth(text)
    propertyChip = { kind: 'subject', text, x: centerX - width / 2, y: headerBottom + CONTENT_TOP_GAP, width, height: TEXT_CHIP_HEIGHT }
  }
  // One shared x for every row's own category chip(s) -- the predicate column's own width (see its own
  // comment) plus a gap, the same offset for every row regardless of how long *that* row's own
  // condition chip happens to be, so every category lines up in its own column the way a table's own
  // cells would, rather than trailing whatever text sits to its left.
  const predicateColWidth = predicateColumnWidth(rows)
  const categoryColumnX = predicateColWidth > 0 ? chipX + predicateColWidth + CRITERIA_RIGHT_MARGIN : chipX
  let top = headerBottom + propertyHeaderHeight(subjectLabel)
  const laidOutRows = rows.map((row) => {
    const height = rowHeight(row)
    // The row's test, as a pill (see testPillWidth).
    const label = row.conditionLabel
    const conditionChip = label
      ? { kind: 'test', lead: label.lead, text: label.text, incomplete: label.incomplete, strong: true, x: chipX, y: top + ROW_PADDING_Y, width: testPillWidth(label), height: TEXT_CHIP_HEIGHT }
      : null
    let chipY = top + ROW_PADDING_Y
    const chips = row.otherwise
      ? []
      : row.categoryNames.map((name) => {
          const chip = { x: categoryColumnX, y: chipY, width: estimateLabelWidth(name) + 2 * CHIP_PADDING_X, height: chipHeight, name }
          chipY += chipHeight + CHIP_GAP
          return chip
        })
    const laidOut = {
      id: row.id,
      otherwise: row.otherwise,
      categoriesMissing: Boolean(row.categoriesMissing),
      top,
      height,
      midY: top + height / 2,
      labelY: top + height / 2 + 4,
      conditionChip,
      chips,
    }
    top += height
    return laidOut
  })
  return { centerX, titleY, headerBottom, propertyChip, rows: laidOutRows, icons: headerIcons(rect, editable) }
}
