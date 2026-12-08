import { useEffect, useState } from 'react'
import { onBackgroundWorkChanged } from '../../global/delegate/ClusterEventDelegate'
import { fetchBackgroundWork } from './OperationsDelegate'

// A pass with nothing done for this long shows as stalled (e.g. the node working it went away).
export const STALLED_AFTER_MS = 60_000

// The Background work card: what the system is working on, read again whenever the server says it moved on. While
// anything is under way, the clock ticks too, so a pass that stops moving shows as stalled.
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

  const underWay =
    (work?.recalculations ?? []).length + (work?.sandboxes ?? []).length + (work?.promotions ?? []).length + (work?.linkPromotions ?? []).length +
      (work?.cardinalityPromotions ?? []).length >
    0
  useEffect(() => {
    if (!underWay) return undefined
    const timer = setInterval(() => setNow(Date.now()), 15_000)
    return () => clearInterval(timer)
  }, [underWay])

  const stalled = (w) => now - Date.parse(w.progressedAt ?? w.startedAt) > STALLED_AFTER_MS
  const recalculations = (work?.recalculations ?? []).map((pass) => ({ ...pass, stalled: !pass.stoppedReason && stalled(pass) }))
  const sandboxes = (work?.sandboxes ?? []).map((sandbox) => ({
    ...sandbox,
    itemsLeft: sandbox.types.reduce((sum, t) => sum + t.itemsLeft, 0) + sandbox.itemsQueued,
    stalled: stalled(sandbox),
  }))
  const promotions = (work?.promotions ?? []).map((pass) => ({ ...pass, stalled: stalled(pass) }))
  const linkPromotions = (work?.linkPromotions ?? []).map((pass) => ({ ...pass, stalled: stalled(pass) }))
  const cardinalityPromotions = (work?.cardinalityPromotions ?? []).map((pass) => ({ ...pass, stalled: stalled(pass) }))
  const transitionCountsDue = work?.transitionCountsDue ?? 0
  return {
    status,
    recalculations,
    sandboxes,
    promotions,
    linkPromotions,
    cardinalityPromotions,
    transitionCountsDue,
    failures: work?.failures ?? [],
  }
}
