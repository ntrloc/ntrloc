/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Logs each step of a live schema update, so a console shows where the chain stopped. Plain strings, with line breaks
// flattened so server text can't forge log lines.
const LINE_BREAKS = /[\r\n\u2028\u2029]+/g

export function logInfo(message) {
  console.info(`[ntrloc] ${String(message).replaceAll(LINE_BREAKS, ' ')}`)
}
