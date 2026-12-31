/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { contentUrl, fileLabel, isImage } from './binaryModel'

/** A binary as a tile: a thumbnail of a picture, otherwise its kind and size ("PDF · 1.2 MB"). */
export function BinaryTile({ binary, label }) {
  return isImage(binary?.mimeType) && binary.url ? (
    <img className="binary-thumbnail" src={contentUrl(binary.url)} alt={label ?? fileLabel(binary)} loading="lazy" />
  ) : (
    <span className="binary-file">{fileLabel(binary)}</span>
  )
}
