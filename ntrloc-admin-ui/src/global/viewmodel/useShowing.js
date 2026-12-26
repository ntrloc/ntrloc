/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef } from 'react'

/**
 * What a view is showing now (e.g. the changeset it reads through, or null for live), as a ref an async answer can
 * check: an answer for something the view has since left -- a changeset just applied or discarded, read because live
 * announced the change before the tab left it -- is dropped, so it can't leave an error or stale data behind.
 */
export function useShowing(value) {
  const showing = useRef(value)
  useEffect(() => {
    showing.current = value
  }, [value])
  return showing
}
