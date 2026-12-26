/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/** A time as the admin reads it, in their own zone: the server sends instants, never words for them. */
export function time(iso) {
  return new Date(iso).toLocaleString()
}
