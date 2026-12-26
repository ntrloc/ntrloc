/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useCallback, useEffect, useState } from 'react'
import { useAccessChanged } from '../../../global/viewmodel/useAccessChanged'
import { useWorkspace } from '../../../global/viewmodel/useWorkspace'
import { useShowing } from '../../../global/viewmodel/useShowing'
import { fetchGroupDetail } from '../AccessDelegate'

/**
 * One group's detail: the group, its direct members, and which tab is showing. The view is keyed on the group, so each
 * selection starts fresh; reload refetches after an edit. `initialTab`: the tab to open on, e.g. when a draft's review
 * dialog shows something here.
 */
export function useGroupDetailViewModel(groupId, initialTab) {
  const [detail, setDetail] = useState(null)
  const [status, setStatus] = useState('loading')
  const [tabKey, setTabKey] = useState(initialTab ?? 'overview')
  const { changeset, changesetRevision } = useWorkspace()
  const draftId = changeset?.id ?? null

  const apply = useCallback((loaded) => {
    setDetail(loaded)
    setStatus('ready')
  }, [])

  // Answers for a changeset the tab has since left are dropped (see useShowing).
  const showing = useShowing(draftId)
  const reload = useCallback(
    () =>
      fetchGroupDetail(draftId, groupId)
        .then((loaded) => showing.current === draftId && apply(loaded))
        .catch(() => showing.current === draftId && setStatus('error')),
    [draftId, groupId, apply, showing],
  )

  useEffect(() => {
    void reload()
  }, [reload, changesetRevision])

  useAccessChanged(() => void reload())

  return { status, detail, reload, tabKey, setTabKey }
}
