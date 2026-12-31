/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { contentUrl, fileLabel, previewKind } from './binaryModel'

/**
 * A binary shown over the canvas, as the browser can show it: a picture at full size, a PDF or text in a viewer, audio
 * or video in a player; anything else only says what it is. Always with a way to open it in a new tab, and, given
 * onPlace, to put it on the canvas as a binary node. Closed by ✕, a click outside it, or Escape (the canvas's).
 */
function PreviewView({ binary, title, onClose, onPlace }) {
  const url = contentUrl(binary.url)
  const kind = previewKind(binary.mimeType)
  return (
    <preview-overlay onPointerDown={(e) => e.target === e.currentTarget && onClose()}>
      <preview-panel role="dialog" aria-label={`Preview of ${title}`}>
        <preview-header>
          <span>
            {title} · {fileLabel(binary)}
          </span>
          {onPlace && (
            <Button variant="ghost-secondary" onClick={onPlace}>
              Show on canvas
            </Button>
          )}
          <a href={url} target="_blank" rel="noreferrer">
            Open in a new tab
          </a>
          <IconButton icon="x" label="Close preview" onClick={onClose} />
        </preview-header>
        <preview-body data-kind={kind ?? 'none'}>
          {kind === 'image' && <img src={url} alt={title} />}
          {(kind === 'pdf' || kind === 'text') && <iframe src={url} title={title} />}
          {kind === 'video' && <video src={url} controls />}
          {kind === 'audio' && <audio src={url} controls />}
          {!kind && <p>This kind of file can't be shown here.</p>}
        </preview-body>
      </preview-panel>
    </preview-overlay>
  )
}

export default PreviewView
