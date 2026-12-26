/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * CSRF protection (SecurityConfig): a form posted to this page's own server carries the XSRF-TOKEN cookie's value as
 * its _csrf field. (When this UI first writes with fetch, it wraps fetch to send it as the X-XSRF-TOKEN header, as
 * ntrloc-admin-ui's csrf.js does.)
 */
export function csrfToken() {
  const match = /(?:^|;\s*)XSRF-TOKEN=([^;]*)/.exec(document.cookie)
  return match ? decodeURIComponent(match[1]) : null
}
