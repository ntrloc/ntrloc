/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.springframework.stereotype.Component;

import java.util.List;

import static org.ntrloc.graph.configuration.schema.PropertyType.DECIMAL;
import static org.ntrloc.graph.configuration.schema.PropertyType.INTEGER;
import static org.ntrloc.graph.configuration.schema.PropertyType.STRING;
import static org.ntrloc.graph.configuration.schema.PropertyUsage.REQUIRED;

/** The core binary types, traits and links (docs/ntrloc-binary-space-plan.md §3.1a, §3.3d). Modules add their own. */
@Component
class CoreBinaryTypes implements BinaryTypeDeclarations {

    private static final String DIMENSIONS = "dimensions";
    private static final String DURATION = "duration";
    private static final String PAGED = "paged";
    private static final String TRANSCRIBABLE = "transcribable";
    private static final String TO_IMAGE = "convertibleToImage";
    private static final String TO_VIDEO = "convertibleToVideo";
    private static final String TO_AUDIO = "convertibleToAudio";
    private static final String TO_TEXT = "convertibleToText";
    private static final String TO_DOCUMENT = "convertibleToDocument";
    private static final String IMAGE = "image";
    private static final String RASTER = "raster";
    private static final String VIDEO = "video";
    private static final String AUDIO = "audio";
    private static final String TEXT = "text";
    private static final String DOCUMENT = "document";
    private static final String LANGUAGE = "language";

    @Override
    public List<Trait> traits() {
        return List.of(
                new Trait(DIMENSIONS, "Width and height, in pixels or (vector) points", List.of(
                        new Property("width", "Width", INTEGER),
                        new Property("height", "Height", INTEGER))),
                new Trait(DURATION, "Plays over time", List.of(
                        new Property("durationMs", "Duration in milliseconds", INTEGER))),
                new Trait(PAGED, "Several pages or frames in one file", List.of(
                        new Property("pageCount", "Number of pages", INTEGER))),
                new Trait("timed", "Cues placed in time", List.of(
                        new Property("cueCount", "Number of cues", INTEGER))),
                new Trait(TRANSCRIBABLE, "Has speech that can be transcribed", List.of()),
                new Trait(TO_IMAGE, "Can be converted to an image", List.of()),
                new Trait(TO_VIDEO, "Can be converted to a video", List.of()),
                new Trait(TO_AUDIO, "Can be converted to audio", List.of()),
                new Trait(TO_TEXT, "Can be converted to text", List.of()),
                new Trait(TO_DOCUMENT, "Can be converted to a document", List.of()));
    }

    @Override
    public List<Type> types() {
        return List.of(
                type(IMAGE, "An image", null, List.of("image/*"), List.of(DIMENSIONS, TO_IMAGE), List.of(
                        new Property("colorSpace", "Color space", STRING),
                        new Property("bitDepth", "Bits per channel", INTEGER))),
                type(RASTER, "A raster image", IMAGE, List.of(
                        "image/jpeg", "image/png", "image/gif", "image/tiff", "image/webp", "image/heic", "image/heif",
                        "image/avif", "image/bmp"), List.of(), List.of()),
                type("vector", "A vector image", IMAGE, List.of(
                        "image/svg+xml", "application/postscript", "application/illustrator"), List.of(), List.of()),
                type("raw", "A camera raw image, which needs developing", IMAGE, List.of(
                        "image/x-adobe-dng", "image/x-canon-cr2", "image/x-canon-cr3", "image/x-nikon-nef",
                        "image/x-sony-arw", "image/x-fuji-raf", "image/x-olympus-orf"), List.of(), List.of()),

                type(VIDEO, "A video", null, List.of("video/*"), List.of(DIMENSIONS, DURATION, TRANSCRIBABLE, TO_VIDEO), List.of(
                        new Property("frameRate", "Frames per second", DECIMAL),
                        new Property("videoCodec", "Video codec", STRING),
                        new Property("audioCodec", "Audio codec", STRING))),

                type(AUDIO, "Audio", null, List.of("audio/*"), List.of(DURATION, TRANSCRIBABLE, TO_AUDIO), List.of(
                        new Property("sampleRate", "Samples per second", INTEGER),
                        new Property("channels", "Number of channels", INTEGER),
                        new Property("codec", "Codec", STRING))),

                type(TEXT, "Text", null, List.of("text/*"), List.of(TO_TEXT), List.of(
                        new Property("encoding", "Character encoding", STRING),
                        new Property(LANGUAGE, "Detected language", STRING))),
                type("subtitles", "Subtitles or captions: text cues placed in time", TEXT, List.of(
                        "application/x-subrip", "text/vtt"), List.of("timed"), List.of()),
                type("structured", "Structured text: JSON, CSV, XML", TEXT, List.of(
                        "application/json", "text/csv", "application/xml", "text/xml"), List.of(), List.of()),

                type(DOCUMENT, "A laid-out, paged document", null, List.of(), List.of(PAGED, TO_DOCUMENT), List.of(
                        new Property("title", "Title", STRING),
                        new Property("author", "Author", STRING))),
                type("pdf", "A PDF document", DOCUMENT, List.of("application/pdf"), List.of(), List.of()),
                type("office", "An office document: word processing, presentation or spreadsheet", DOCUMENT, List.of(
                        "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                        "application/vnd.oasis.opendocument.text", "application/vnd.oasis.opendocument.spreadsheet",
                        "application/vnd.oasis.opendocument.presentation",
                        // What content detection reports for office files when it doesn't open the container.
                        "application/x-tika-ooxml", "application/x-tika-msoffice"), List.of(), List.of()),

                type(BinarySchema.UNKNOWN, "Not recognized: only size, hash and mime type are known", null, List.of(),
                        List.of(), List.of()));
    }

    // A conversion stays in its family: what an image is converted to is an image, so only something convertible to an
    // image can be what an image was converted from. Keyed limits (one transcript per language) aren't enforced yet.
    @Override
    public List<Link> links() {
        return List.of(
                conversion(TO_IMAGE, "imageConversions", IMAGE),
                conversion(TO_VIDEO, "videoConversions", VIDEO),
                conversion(TO_AUDIO, "audioConversions", AUDIO),
                conversion(TO_TEXT, "textConversions", TEXT),
                conversion(TO_DOCUMENT, "documentConversions", DOCUMENT),
                new Link(List.of(
                        new Perspective(VIDEO, "keyframes", "Frames chosen to show the video's content", 0, null),
                        new Perspective(RASTER, "keyframeOf", "The video this frame was taken from", 0, 1)), List.of(
                        new Property("offsetMs", "Where in the video, in milliseconds", INTEGER, REQUIRED),
                        new Property("sceneScore", "How much the scene changed here", DECIMAL))),
                new Link(List.of(
                        new Perspective(VIDEO, "posterFrame", "The frame the system chose to stand for the video", 0, 1),
                        new Perspective(RASTER, "posterFrameOf", "The video this frame stands for", 0, 1)), List.of(
                        new Property("offsetMs", "Where in the video, in milliseconds, if taken from it", INTEGER))),
                new Link(List.of(
                        new Perspective(TRANSCRIBABLE, "transcripts", "What was said, as text", 0, null),
                        new Perspective(TEXT, "transcriptOf", "What this transcribes", 0, 1)), List.of(
                        new Property(LANGUAGE, "The transcript's language", STRING, REQUIRED))),
                new Link(List.of(
                        new Perspective(VIDEO, "captions", "Text to show over the video", 0, null),
                        new Perspective("subtitles", "captionsFor", "The video these captions are for", 0, 1)), List.of(
                        new Property(LANGUAGE, "The captions' language", STRING, REQUIRED),
                        new Property("kind", "Subtitles, or captions for the deaf and hard of hearing (SDH)", STRING))),
                new Link(List.of(
                        new Perspective(PAGED, "pageRenders", "Pages rendered as images", 0, null),
                        new Perspective(RASTER, "pageRenderOf", "What this is a page of", 0, 1)), List.of(
                        new Property("page", "Which page, from 1", INTEGER, REQUIRED))),
                new Link(List.of(
                        new Perspective(VIDEO, "audioTracks", "The video's audio tracks, on their own", 0, null),
                        new Perspective(AUDIO, "audioTrackOf", "The video this track came from", 0, 1)), List.of(
                        new Property("track", "Which track, from 1", INTEGER, REQUIRED),
                        new Property(LANGUAGE, "The track's language", STRING))),
                new Link(List.of(
                        new Perspective(IMAGE, "crops", "Regions cut from the image", 0, null),
                        new Perspective(RASTER, "cropOf", "The image this region was cut from", 0, 1)), List.of(
                        new Property("x", "Left edge, as a fraction of the source's width", DECIMAL, REQUIRED),
                        new Property("y", "Top edge, as a fraction of the source's height", DECIMAL, REQUIRED),
                        new Property("width", "Width, as a fraction of the source's width", DECIMAL, REQUIRED),
                        new Property("height", "Height, as a fraction of the source's height", DECIMAL, REQUIRED))));
    }

    private static Link conversion(String from, String conversions, String to) {
        return new Link(List.of(
                new Perspective(from, conversions, "Conversions to another format or size", 0, null),
                new Perspective(to, "convertedFrom", "What this was converted from", 0, 1)), List.of());
    }

    private static Type type(String name, String description, String supertype, List<String> mimeTypes,
                             List<String> traits, List<Property> properties) {
        return new Type(name, description, supertype, false, mimeTypes, traits, properties);
    }
}
