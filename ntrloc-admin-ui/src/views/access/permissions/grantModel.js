/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Pure logic over permissions and groups. A principal's grants are a list of permissions (the grants
// API's shape), each described by:
//   { kind: 'itemType', itemTypeId, op }                     op: 'read' | 'create'
//   { kind: 'category', categoryId, area: 'item', op }           op: 'read' | 'delete'
//   { kind: 'category', categoryId, area: 'property', targetId, op }     op: 'read' | 'write'
//   { kind: 'category', categoryId, area: 'linkProperty', targetId, op } op: 'read' | 'write'
//   { kind: 'category', categoryId, area: 'perspective', targetId, op }  op: 'read' | 'create' | 'delete'
//   { kind: 'category', categoryId, area: 'transition', targetId }
//   { kind: 'category', categoryId, area: 'start', targetId }

// Groups as a tree for CheckboxTree ({ key, label, children }): roots are groups with no parent, and
// each group sits under every parent it has, so a group with two parents appears twice. `extra(group)`
// adds fields to a group's node (e.g. disabled).
export function groupHierarchy(groups, extra = () => ({})) {
  const node = (group, path) => ({
    key: group.id,
    label: group.name,
    ...extra(group),
    children: groups
      .filter((g) => g.parentIds.includes(group.id) && !path.has(g.id))
      .map((g) => node(g, new Set(path).add(g.id))),
  })
  return groups.filter((g) => g.parentIds.length === 0).map((g) => node(g, new Set([g.id])))
}

// Every group below this one, nearest first.
export function subgroupsOf(groupId, groups) {
  const below = []
  let level = [groupId]
  while (level.length > 0) {
    const next = groups.filter((g) => g.parentIds.some((p) => level.includes(p)))
    below.push(...next)
    level = next.map((g) => g.id)
  }
  return below
}

const RANK = { modified: 1, notice: 2, reconcile: 3 }

// The mark to show where several apply: needs reconciling, then changed in live, then changed in the draft.
export function strongestMark(...marks) {
  return marks.reduce((a, b) => ((RANK[b] ?? 0) > (RANK[a] ?? 0) ? b : a), null)
}

// What a live-change notice (DraftNotice: { latest, changes }) concerns in the Access view: the users and
// groups it's about, and for each, the tab it belongs to ('overview' or 'membership').
function noticeTargets(notice) {
  const [type, ...rest] = notice.latest.elementKey.split(':')
  switch (type) {
    case 'group':
      return [{ kind: 'group', id: rest[0], area: 'overview' }]
    case 'user':
      return [{ kind: 'user', id: rest[0], area: 'overview' }]
    case 'membership':
      return [
        { kind: 'group', id: rest[0], area: 'overview' },
        { kind: 'user', id: rest[1], area: 'membership' },
      ]
    default:
      return []
  }
}

// Where Show takes a notice: the user or group it's about first, on its tab ('overview' or 'groups', the
// detail views' tab keys). Null for one with nowhere to show (a deleted category).
export function noticeFocus(notice) {
  const target = noticeTargets(notice)[0]
  if (!target) return null
  const tab = { overview: 'overview', membership: 'groups' }[target.area]
  return { kind: target.kind, id: target.id, tab }
}

// A draft's live-change notices, for the trail of marks and the details panels.
export function indexNotices(notices) {
  const entries = notices.map((notice) => ({ notice, targets: noticeTargets(notice) }))
  const about = (principal) =>
    entries.filter((e) => e.targets.some((t) => t.kind === principal.kind && t.id === principal.id))
  const mark = (found) => (found ? 'notice' : null)
  return {
    any: notices.length > 0,
    kindMark: (kind) => mark(entries.some((e) => e.targets.some((t) => t.kind === kind))),
    principalMark: (principal) => mark(about(principal).length > 0),
    areaMark: (principal, area) => mark(about(principal).some((e) => e.targets.some((t) => t.id === principal.id && t.area === area))),
    noticesFor: (principal) => about(principal).map((e) => e.notice),
  }
}

// A live-change notice in words.
export function describeNotice(notice) {
  const { kind, before, after } = notice.latest
  switch (kind) {
    case 'group.created':
      return after.parentName ? `Group ${after.name} was created under ${after.parentName}.` : `Group ${after.name} was created.`
    case 'group.renamed':
      return `Group ${before.name} was renamed ${after.name}.`
    case 'group.moved':
      return `${after.name} was moved from ${before.parentName ?? 'the top'} to ${after.parentName}.`
    case 'group.deleted':
      return `Group ${before.name} was deleted, with its grants.`
    case 'membership.added':
      return `${after.userName} was added to ${after.groupName}.`
    case 'membership.removed':
      return `${before.userName} was removed from ${before.groupName}.`
    case 'user.created':
      return `User ${after.displayName} was created.`
    case 'user.updated':
      if ('isAdmin' in after) return `${after.displayName} ${after.isAdmin ? 'was made an admin' : 'is no longer an admin'}.`
      return `${after.displayName}'s details were changed.`
    case 'user.deleted':
      return `User ${before.displayName} was deleted, with their grants.`
    case 'category.deleted':
      return `Category ${before.name} was deleted.`
    default:
      return 'Something changed.'
  }
}

// Who or what made a notice's latest change, and when: "by Pat · 10:42" or "system (startup) · 10:42".
export function describeNoticeOrigin(notice) {
  const { actorName, source, at } = notice.latest
  const when = new Date(at).toLocaleString()
  const from = source ? ` (${source})` : ''
  const who = actorName ? `by ${actorName}${from}` : `system${from}`
  const more = notice.changes > 1 ? ` · ${notice.changes} changes` : ''
  return `${who} · ${when}${more}`
}
