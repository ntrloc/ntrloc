/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { formatSize } from '../search/itempane/ItemPaneBinariesModel'
import PropertyTree from '../search/itempane/PropertyTree'
import '../search/itempane/ItemPaneView.css'

/** The content, as a browser can show it: an image, a video or audio to play, or else a link to open it. */
function Content({ binary }) {
  const type = binary.mimeType ?? ''
  if (type.startsWith('image/') && type !== 'image/tiff')
    return <img className="inventory-binary-content" src={binary.url} alt="" />
  if (type.startsWith('video/'))
    return (
      <video className="inventory-binary-content" src={binary.url} controls preload="metadata">
        <track kind="captions" />
      </video>
    )
  if (type.startsWith('audio/'))
    return (
      <audio className="inventory-binary-content" src={binary.url} controls preload="metadata">
        <track kind="captions" />
      </audio>
    )
  return (
    <a href={binary.url} target="_blank" rel="noreferrer">
      Open the content
    </a>
  )
}

function Fact({ name, children }) {
  return (
    <div className="item-pane-property">
      <span className="item-pane-property-name">{name}</span>
      <span className="item-pane-property-value">{children}</span>
    </div>
  )
}

/** Who or what made it: a person's upload, or the system's tool, with the binary it was made from. */
function Provenance({ provenance }) {
  if (!provenance) return null
  if (provenance.origin === 'PERSON')
    return <Fact name="uploaded by">{provenance.uploadedBy?.email ?? 'a person'}</Fact>
  return (
    <>
      <Fact name="made by">{[provenance.tool, provenance.version].filter(Boolean).join(' ')}</Fact>
      {provenance.profile && <Fact name="profile">{provenance.profile}</Fact>}
      {provenance.parameters && <PropertyTree properties={{ parameters: provenance.parameters }} />}
      {provenance.madeFrom && <Fact name="made from">{provenance.madeFrom}</Fact>}
    </>
  )
}

/**
 * A binary on the canvas: its content, what it is (binary type, mime type, size, hashes), where it came from, and its
 * properties -- those its binary type declares, then what extraction found, as it found it. Read-only.
 */
function BinaryInspector({ node }) {
  const { binary } = node
  const hasProperties = Object.keys(binary.properties ?? {}).length > 0
  return (
    <item-pane-view>
      {binary.url && <Content binary={binary} />}
      <div className="inventory-binary-facts">
        <Fact name="binary type">{binary.binaryType}</Fact>
        <Fact name="mime type">{binary.mimeType ?? 'unknown'}</Fact>
        <Fact name="size">{formatSize(binary.length)}</Fact>
        <Fact name="sha256">{binary.hash?.sha256}</Fact>
        <Fact name="md5">{binary.hash?.md5}</Fact>
        <Fact name="created">{new Date(binary.createdAt).toLocaleString()}</Fact>
        <Provenance provenance={binary.provenance} />
      </div>
      <span className="item-pane-link-perspective">Properties</span>
      {hasProperties ? (
        <PropertyTree properties={binary.properties} />
      ) : (
        <p className="inventory-inspector-note">No properties recorded.</p>
      )}
    </item-pane-view>
  )
}

export default BinaryInspector
