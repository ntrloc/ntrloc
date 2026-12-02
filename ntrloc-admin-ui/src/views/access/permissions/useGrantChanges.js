import { useMemo } from 'react'
import { useDraftMode } from '../../../global/viewmodel/useDraftMode'
import { indexGroupChanges } from '../groups/groupChangesModel'
import { indexNotices, strongestMark } from './grantModel'

// The current draft's group and membership changes and live-change notices, merged for the trail of
// marks: each place gets the strongest mark that applies (strongestMark). None while live. (Grants come
// from roles and aren't drafted, docs/ntrloc-roles-plan.md A.4.)
export function useGrantChanges() {
  const { groupChanges, membershipChanges, notices } = useDraftMode()
  return useMemo(() => {
    const groups = indexGroupChanges(groupChanges, membershipChanges)
    const live = indexNotices(notices)
    return {
      kindMark: (kind) => strongestMark(groups.kindMark(kind), live.kindMark(kind)),
      principalMark: (principal) => strongestMark(groups.principalMark(principal), live.principalMark(principal)),
      // A user's or group's tab: 'overview' or 'membership'.
      tabMark: (principal, area) => strongestMark(groups.areaMark(principal, area), live.areaMark(principal, area)),
      noticesFor: live.noticesFor,
      live,
      groups,
    }
  }, [groupChanges, membershipChanges, notices])
}
