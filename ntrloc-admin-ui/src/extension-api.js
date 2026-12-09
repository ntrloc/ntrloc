// The admin UI's public API for extensions: what an extension bundle may use from the host page, exposed as
// window.NtrlocAdminUI by main.jsx and imported by extensions as '@ntrloc/admin-ui' (externalized to that global in
// their Vite build, like react -- see runtimes/domain-1/admin-ui-extensions/example/vite.config.js).
//
// A contract, not a convenience re-export: extensions outside this repo (commercial modules, users' own) build against
// it, so it is curated -- generic controls and hooks only, nothing tied to one view's internals -- and VERSION goes up
// whenever something here changes incompatibly. Everything not listed stays free to change. The controls' CSS ships in
// the host bundle already, so an extension using them looks native without carrying styles of its own.
import Accordion from './controls/accordion/Accordion'
import Button from './controls/button/Button'
import ChevronIcon from './controls/chevron-icon/ChevronIcon'
import CollapsibleCard from './controls/collapsible-card/CollapsibleCard'
import CollapsiblePanel from './controls/collapsible-panel/CollapsiblePanel'
import { useCollapsiblePanel } from './controls/collapsible-panel/useCollapsiblePanel'
import Dialog from './controls/dialog/Dialog'
import FieldLabel from './controls/field-label/FieldLabel'
import Filter from './controls/filter/Filter'
import Icon from './controls/icon/Icon'
import IconButton from './controls/icon-button/IconButton'
import Input from './controls/input/Input'
import ModalPopupView from './controls/modal/ModalPopupView'
import CheckboxOptionList from './controls/option-list/CheckboxOptionList'
import OptionList from './controls/option-list/OptionList'
import Pager from './controls/pager/Pager'
import PopoverButton from './controls/popover-button/PopoverButton'
import Select from './controls/select/Select'
import Switch from './controls/switch/Switch'
import TabView from './controls/tabview/TabView'
import { fetchMe } from './global/delegate/AccountDelegate'
import { onAccessChanged, onSchemaChanged } from './global/delegate/ClusterEventDelegate'
import { logInfo } from './global/log'
import { useDelayedLoading } from './global/viewmodel/useDelayedLoading'
import { useShowing } from './global/viewmodel/useShowing'

// 1: the first published surface.
export const VERSION = 1

export {
  // Controls
  Accordion,
  Button,
  CheckboxOptionList,
  ChevronIcon,
  CollapsibleCard,
  CollapsiblePanel,
  Dialog,
  FieldLabel,
  Filter,
  Icon,
  IconButton,
  Input,
  ModalPopupView,
  OptionList,
  Pager,
  PopoverButton,
  Select,
  Switch,
  TabView,
  // Hooks
  useCollapsiblePanel,
  useDelayedLoading,
  useShowing,
  // Services
  fetchMe,
  logInfo,
  onAccessChanged,
  onSchemaChanged,
}
