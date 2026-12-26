/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchBranding, fetchMe } from './LayoutDelegate'

/** The domain's display name and the signed-in user's email, once loaded; empty until then, or if they can't be. */
export function useLayoutViewModel() {
  const [domain, setDomain] = useState('')
  const [user, setUser] = useState('')

  useEffect(() => {
    let current = true
    void fetchBranding().then((branding) => current && setDomain(branding?.displayName ?? ''))
    void fetchMe().then((me) => current && setUser(me?.email ?? ''))
    return () => {
      current = false
    }
  }, [])

  return { domain, user }
}
