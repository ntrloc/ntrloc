/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * An item's displayBinary (the value of its type's display binary property, as projections give it: { id, mimeType, url
 * }) as an image a browser can show, or null: no display binary, or one no browser draws (a TIFF, a PDF). Its url is
 * the one to fetch, whether the item is held here or reached in another domain.
 */
const BROWSER_IMAGE_TYPES = new Set([
  'image/png',
  'image/jpeg',
  'image/gif',
  'image/webp',
  'image/avif',
  'image/svg+xml',
  'image/bmp',
])

export function displayImageUrl(displayBinary) {
  if (!displayBinary?.url || !BROWSER_IMAGE_TYPES.has(displayBinary.mimeType)) return null
  return displayBinary.url
}
