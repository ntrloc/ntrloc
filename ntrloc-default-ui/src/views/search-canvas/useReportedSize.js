/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef } from 'react'

/** A ref for a node's element that reports its size, in canvas units, whenever it changes: for the lines that meet it. */
export function useReportedSize(onSize) {
  const ref = useRef(null)
  const report = useRef(onSize)
  report.current = onSize
  useEffect(() => {
    const el = ref.current
    const observer = new ResizeObserver(() => report.current({ width: el.offsetWidth, height: el.offsetHeight }))
    observer.observe(el)
    return () => observer.disconnect()
  }, [])
  return ref
}
