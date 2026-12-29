/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import './DiagramCanvas.css'

/**
 * An SVG showing the part of a diagram useDiagramView says. Read-only, it sizes to the diagram; interactive, it fills
 * its container. overlay: HTML over the canvas, not moving with it. onBackgroundPress: a press on the canvas itself.
 */
function DiagramCanvas({ canvas, label, className, overlay, onBackgroundPress, children }) {
  const { containerRef, view, height, interactive, onBackgroundPointerDown } = canvas
  const classes = ['diagram-canvas', interactive && 'diagram-canvas-interactive', className].filter(Boolean).join(' ')
  return (
    <div
      ref={containerRef}
      className={classes}
      style={interactive ? undefined : { height }}
      onPointerDown={(event) => {
        onBackgroundPress?.(event)
        onBackgroundPointerDown(event)
      }}
    >
      {view && (
        <svg
          className="diagram-canvas-svg"
          viewBox={`${view.x} ${view.y} ${view.width / view.zoom} ${view.height / view.zoom}`}
          role="img"
          aria-label={label}
        >
          {children}
        </svg>
      )}
      {overlay}
    </div>
  )
}

export default DiagramCanvas
