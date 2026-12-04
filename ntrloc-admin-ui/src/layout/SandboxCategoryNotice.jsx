import { useSandboxCategoryNoticeViewModel } from './SandboxCategoryNoticeViewModel'
import './SandboxCategoryNotice.css'

const count = (n, one, many) => `${n.toLocaleString()} ${n === 1 ? one : many}`

// Under the header in a sandbox whose changeset changes pipelines (docs/ntrloc-changesets-plan.md step 5.7): while the
// sandbox is still working out its items' categories, and then how many items it puts in other categories than live.
function SandboxCategoryNotice() {
  const vm = useSandboxCategoryNoticeViewModel()
  if (!vm || (!vm.evaluating && vm.itemsDiffering === 0)) return null

  return (
    <sandbox-category-notice role="status" data-testid="sandbox-category-notice">
      {vm.evaluating
        ? `Working out categories in this sandbox (${vm.evaluatingTypes.join(', ')})${vm.itemsLeft > 0 ? `: ${count(vm.itemsLeft, 'item', 'items')} left` : ''}. Until then, some items show live's categories.`
        : `In this sandbox, ${count(vm.itemsDiffering, 'item is', 'items are')} in other categories than in live (${vm.differingTypes.join(', ')}).`}
    </sandbox-category-notice>
  )
}

export default SandboxCategoryNotice
