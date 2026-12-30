/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import './TextBox.css'

/**
 * A boxed, unlabelled text field that sits in a row of Selects and looks like one: for a value typed in among choices
 * (a search criterion's value). Input is the labelled field of a form. Everything else goes to the <input>.
 */
function TextBox({ className = '', ...rest }) {
  const classes = ['text-box', className].filter(Boolean).join(' ')
  return <input type="text" className={classes} {...rest} />
}

export default TextBox
