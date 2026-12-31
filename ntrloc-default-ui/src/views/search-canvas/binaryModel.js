/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * Binaries as the canvas shows them: held by an item through a binary link ({ binaryId, mimeType, length, url, link:
 * { linkId, properties } }), stored and offered to attach ({ binaryId, mimeType, length, url }), or a file chosen here.
 */

/** Whether a browser shows it as a picture. TIFF isn't, in most. */
export const isImage = (mimeType) => Boolean(mimeType?.startsWith('image/')) && mimeType !== 'image/tiff'

/** How the preview shows it: 'image', 'pdf', 'video', 'audio', 'text', or null when only opening it elsewhere will do. */
export function previewKind(mimeType) {
  if (isImage(mimeType)) return 'image'
  if (mimeType === 'application/pdf') return 'pdf'
  if (mimeType?.startsWith('video/')) return 'video'
  if (mimeType?.startsWith('audio/')) return 'audio'
  if (mimeType?.startsWith('text/')) return 'text'
  return null
}

/** A size in bytes, as people say it: "940 B", "1.2 KB", "3.4 MB". */
export function sizeLabel(length) {
  if (length === null || length === undefined) return ''
  if (length < 1024) return `${length} B`
  const units = ['KB', 'MB', 'GB']
  let value = length / 1024
  let unit = 0
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024
    unit++
  }
  return `${value < 10 ? value.toFixed(1) : Math.round(value)} ${units[unit]}`
}

/** What kind of file it is, briefly: "PDF", "PNG", or the type's own name. */
export function kindLabel(mimeType) {
  if (!mimeType) return 'File'
  const sub = mimeType.split('/')[1] ?? mimeType
  return sub.replace(/^x-/, '').split(/[.+;]/)[0].toUpperCase()
}

/** A file chip's words: "PDF · 1.2 MB". */
export const fileLabel = (binary) => [kindLabel(binary?.mimeType), sizeLabel(binary?.length)].filter(Boolean).join(' · ')

/** A binary's content, through this server (the dev proxy included): the URL's path and query, without its host. */
export function contentUrl(url) {
  if (!url) return null
  if (url.startsWith('blob:')) return url
  const parsed = new URL(url, window.location.href)
  return parsed.pathname + parsed.search
}

let nextAddKey = 1

/**
 * A binary to attach, pending until the change is saved: a file chosen here (shown from the local file, uploaded on
 * save) or a stored binary picked, with its binary link's property values (by path).
 */
export function newBinaryAdd({ file, binary }) {
  return { key: `b${nextAddKey++}`, file, binary, url: file ? URL.createObjectURL(file) : binary.url, values: {} }
}

/** What a pending add is, as a tile shows it: a file's type and size, or the stored binary's. */
export const addAsBinary = (add) => (add.file ? { mimeType: add.file.type, length: add.file.size, url: add.url } : add.binary)

/** Lets go of what a pending add holds in the browser (a chosen file's preview). */
export function releaseAdd(add) {
  if (add.file) URL.revokeObjectURL(add.url)
}
