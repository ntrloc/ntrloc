/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'

const DEFAULT_DELAY_MS = 2000

/**
 * Loading, but only once it's lasted delayMs, so fast calls don't flicker; clears at once. The effect owns a timer, so
 * oxlint's set-state-in-effect warning doesn't apply.
 */
export function useDelayedLoading(isLoading, delayMs = DEFAULT_DELAY_MS) {
  const [showSpinner, setShowSpinner] = useState(false)

  useEffect(() => {
    if (!isLoading) {
      // oxlint-disable-next-line react/set-state-in-effect -- see file comment above
      setShowSpinner(false)
      return
    }
    const timer = setTimeout(() => setShowSpinner(true), delayMs)
    return () => clearTimeout(timer)
  }, [isLoading, delayMs])

  return showSpinner
}
