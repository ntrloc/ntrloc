import BackgroundWorkCard from './BackgroundWorkCard'
import ChangeLogCard from './ChangeLogCard'
import './OperationsView.css'

// Running ntrloc itself, rather than its content: the work it's doing in the background, and how long the changelog
// keeps entries.
function OperationsView() {
  return (
    <operations-view>
      <BackgroundWorkCard />
      <ChangeLogCard />
    </operations-view>
  )
}

export default OperationsView
