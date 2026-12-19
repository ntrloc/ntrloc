import Navbar from './Navbar'
import DraftNoticeBar from './DraftNoticeBar'
import SandboxCategoryNotice from './SandboxCategoryNotice'
import Sidebar from './Sidebar'
import Content from './Content'
import './LayoutView.css'

function LayoutView({ extensions = [], optionalViews = {}, children }) {
  return (
    <layout-view>
      <Navbar />
      <DraftNoticeBar />
      <SandboxCategoryNotice />
      <layout-view-body>
        <Sidebar extensions={extensions} optionalViews={optionalViews} />
        <Content>{children}</Content>
      </layout-view-body>
    </layout-view>
  )
}

export default LayoutView
