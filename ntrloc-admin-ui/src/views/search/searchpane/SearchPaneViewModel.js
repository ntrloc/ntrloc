/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState, useSyncExternalStore } from 'react'
import { useWorkspace } from '../../../global/viewmodel/useWorkspace'
import { SearchModel } from './SearchModel'

/** One pane's SearchModel, and pages derived from its offset, limit and total, as a separate pageable for Pager. */
export function useSearchPaneViewModel() {
  const { sandbox } = useWorkspace()
  const draftId = sandbox?.id ?? null
  const [model] = useState(() => new SearchModel(draftId))
  useEffect(() => model.setDraftId(draftId), [model, draftId])
  const searchStatus = useSyncExternalStore(model.subscribe, model.getStatus)
  const results = useSyncExternalStore(model.subscribe, model.getItems)
  const offset = useSyncExternalStore(model.subscribe, model.getOffset)
  const limit = useSyncExternalStore(model.subscribe, model.getLimit)
  const totalCount = useSyncExternalStore(model.subscribe, model.getTotalCount)

  const pageable = {
    currentPage: () => Math.floor(offset / limit) + 1,
    totalPages: () => Math.max(1, Math.ceil(totalCount / limit)),
    moveToPreviousPage: () => model.fetchOffset(offset - limit),
    moveToNextPage: () => model.fetchOffset(offset + limit),
    moveToPage: (page) => model.fetchOffset((page - 1) * limit),
  }

  // Items aren't drafted yet, so a draft only reads them.
  const writable = draftId === null
  return { searchStatus, results, runSearch: model.search, deleteItem: model.deleteItem, writable, pageable }
}
