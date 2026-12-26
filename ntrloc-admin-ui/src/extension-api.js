/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * The admin UI's API for extensions, exposed as window.NtrlocAdminUI and imported as '@ntrloc/admin-ui'. A contract for
 * code outside this repo: only generic controls and hooks, and VERSION goes up on any incompatible change. The
 * controls' CSS ships with the host.
 */
import Accordion from './controls/accordion/Accordion'
import Button from './controls/button/Button'
import ChevronIcon from './controls/chevron-icon/ChevronIcon'
import CollapsibleCard from './controls/collapsible-card/CollapsibleCard'
import CollapsiblePanel from './controls/collapsible-panel/CollapsiblePanel'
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

/** 1: the first published surface. */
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
}

// Hooks
export { useCollapsiblePanel } from './controls/collapsible-panel/useCollapsiblePanel'
export { useDelayedLoading } from './global/viewmodel/useDelayedLoading'
export { useShowing } from './global/viewmodel/useShowing'

// Services
export { fetchMe } from './global/delegate/AccountDelegate'
export { onAccessChanged, onSchemaChanged } from './global/delegate/ClusterEventDelegate'
export { logInfo } from './global/log'
