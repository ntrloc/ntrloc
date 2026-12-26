/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { onBackgroundWorkChanged } from '../../global/delegate/ClusterEventDelegate'
import { fetchBackgroundWork } from './OperationsDelegate'

/** A pass with nothing done for this long shows as stalled (e.g. the node working it went away). */
export const STALLED_AFTER_MS = 60_000

/** Kinds of work the card shows in its own way; any other kind shows by its label and the fields every kind has. */
const KNOWN_KINDS = new Set([
  'category-recalculation',
  'category-recalculation-failure',
  'conformance-promotion',
  'link-conformance-promotion',
  'cardinality-promotion',
  'transition-counts',
  'sandbox-categories',
])

/**
 * The Background work card: what the system is working on, read again whenever the server says it moved on. While
 * anything is under way, the clock ticks too, so a pass that stops moving shows as stalled.
 */
export function useBackgroundWorkCardViewModel() {
  const [work, setWork] = useState(null)
  const [status, setStatus] = useState('loading')
  const [now, setNow] = useState(() => Date.now())

  useEffect(() => {
    let current = true
    function load() {
      fetchBackgroundWork()
        .then((loaded) => {
          if (!current) return
          setWork(loaded)
          setNow(Date.now())
          setStatus('ready')
        })
        .catch(() => current && setStatus('error'))
    }
    load()
    const unsubscribe = onBackgroundWorkChanged(load)
    return () => {
      current = false
      unsubscribe()
    }
  }, [])

  const all = work?.work ?? []
  const ofKind = (kind) => all.filter((w) => w.kind === kind)
  const underWay = all.some((w) => w.startedAt)
  useEffect(() => {
    if (!underWay) return undefined
    const timer = setInterval(() => setNow(Date.now()), 15_000)
    return () => clearInterval(timer)
  }, [underWay])

  const stalled = (w) => now - Date.parse(w.progressedAt ?? w.startedAt) > STALLED_AFTER_MS
  const recalculations = ofKind('category-recalculation').map((pass) => ({ ...pass, stalled: !pass.stoppedReason && stalled(pass) }))
  const sandboxes = ofKind('sandbox-categories').map((sandbox) => ({
    ...sandbox,
    itemsLeft: sandbox.types.reduce((sum, t) => sum + t.itemsLeft, 0) + sandbox.itemsQueued,
    stalled: stalled(sandbox),
  }))
  const promotions = ofKind('conformance-promotion').map((pass) => ({ ...pass, stalled: stalled(pass) }))
  const linkPromotions = ofKind('link-conformance-promotion').map((pass) => ({ ...pass, stalled: stalled(pass) }))
  const cardinalityPromotions = ofKind('cardinality-promotion').map((pass) => ({ ...pass, stalled: stalled(pass) }))
  const transitionCountsDue = ofKind('transition-counts').reduce((sum, t) => sum + t.countsLeft, 0)
  const other = all.filter((w) => !KNOWN_KINDS.has(w.kind)).map((w) => ({ ...w, stalled: Boolean(w.startedAt) && stalled(w) }))
  return {
    status,
    recalculations,
    sandboxes,
    promotions,
    linkPromotions,
    cardinalityPromotions,
    transitionCountsDue,
    other,
    failures: ofKind('category-recalculation-failure'),
  }
}
