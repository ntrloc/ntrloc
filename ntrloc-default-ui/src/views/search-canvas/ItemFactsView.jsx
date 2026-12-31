/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'

/**
 * What the display picks of an item's states (per state machine, the state it's in, or — for one it hasn't entered)
 * and its categories. facts, on an item node: whether the user is an admin, who may have its categories decided again
 * (onRecalculate), and how the last recalculation went (recalculation: { busy, note }).
 */
export function ItemFacts({ item, display, facts }) {
  const states = Object.entries(item.states ?? {})
  return (
    <>
      {display.states && states.length > 0 && (
        <item-facts role="group" aria-label="states">
          <span className="result-row-name">states</span>
          <result-rows>
            {states.map(([machine, state]) => (
              <result-row key={machine}>
                <span className="result-row-name">{machine}</span>
                <span className="result-row-value">{state?.currentState ?? '—'}</span>
              </result-row>
            ))}
          </result-rows>
        </item-facts>
      )}
      {display.categories && item.categories && (
        <item-facts role="group" aria-label="categories">
          <span className="result-row-name">categories</span>
          <span className="item-facts-value">{item.categories.length ? item.categories.join(', ') : 'none'}</span>
          {facts?.isAdmin && (
            <item-facts-actions>
              <Button variant="ghost-secondary" onClick={facts.onRecalculate} disabled={facts.recalculation.busy}>
                {facts.recalculation.busy ? 'Recalculating…' : 'Recalculate categories'}
              </Button>
              {facts.recalculation.note && <span className="item-facts-note">{facts.recalculation.note}</span>}
            </item-facts-actions>
          )}
        </item-facts>
      )}
    </>
  )
}

/** What's said of an item behind its type (conformanceModel.laggingLines): always shown while it is. */
export function Lagging({ lines }) {
  if (lines.length === 0) return null
  return (
    <item-lagging role="note" aria-label="Behind its type">
      {lines.map((line) => (
        <div key={line.text}>
          <p>{line.text}</p>
          {line.details.length > 0 && (
            <ul>
              {line.details.map((d) => (
                <li key={d}>{d}</li>
              ))}
            </ul>
          )}
        </div>
      ))}
    </item-lagging>
  )
}
