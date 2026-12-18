package org.ntrloc.graph.db.partition.binary.schema;

import org.springframework.stereotype.Component;

import java.util.List;

import static org.ntrloc.graph.db.partition.schema.definition.PropertyType.DECIMAL;
import static org.ntrloc.graph.db.partition.schema.definition.PropertyType.INTEGER;
import static org.ntrloc.graph.db.partition.schema.definition.PropertyType.STRING;
import static org.ntrloc.graph.db.partition.schema.definition.PropertyUsage.REQUIRED;

/** The core binary types, traits and links (docs/ntrloc-binary-space-plan.md §3.1a, §3.3d). Modules add their own. */
@Component
class CoreBinaryTypes implements BinaryTypeDeclarations {

    @Override
    public List<Trait> traits() {
        return List.of(
                new Trait("dimensions", "Width and height, in pixels or (vector) points", List.of(
                        new Property("width", "Width", INTEGER),
                        new Property("height", "Height", INTEGER))),
                new Trait("duration", "Plays over time", List.of(
                        new Property("durationMs", "Duration in milliseconds", INTEGER))),
                new Trait("paged", "Several pages or frames in one file", List.of(
                        new Property("pageCount", "Number of pages", INTEGER))),
                new Trait("timed", "Cues placed in time", List.of(
                        new Property("cueCount", "Number of cues", INTEGER))),
                new Trait("transcribable", "Has speech that can be transcribed", List.of()),
                new Trait("convertibleToImage", "Can be converted to an image", List.of()),
                new Trait("convertibleToVideo", "Can be converted to a video", List.of()),
                new Trait("convertibleToAudio", "Can be converted to audio", List.of()),
                new Trait("convertibleToText", "Can be converted to text", List.of()),
                new Trait("convertibleToDocument", "Can be converted to a document", List.of()));
    }

    @Override
    public List<Type> types() {
        return List.of(
                type("image", "An image", null, List.of("image/*"), List.of("dimensions", "convertibleToImage"), List.of(
                        new Property("colorSpace", "Color space", STRING),
                        new Property("bitDepth", "Bits per channel", INTEGER))),
                type("raster", "A raster image", "image", List.of(
                        "image/jpeg", "image/png", "image/gif", "image/tiff", "image/webp", "image/heic", "image/heif",
                        "image/avif", "image/bmp"), List.of(), List.of()),
                type("vector", "A vector image", "image", List.of(
                        "image/svg+xml", "application/postscript", "application/illustrator"), List.of(), List.of()),
                type("raw", "A camera raw image, which needs developing", "image", List.of(
                        "image/x-adobe-dng", "image/x-canon-cr2", "image/x-canon-cr3", "image/x-nikon-nef",
                        "image/x-sony-arw", "image/x-fuji-raf", "image/x-olympus-orf"), List.of(), List.of()),

                type("video", "A video", null, List.of("video/*"), List.of("dimensions", "duration", "transcribable", "convertibleToVideo"), List.of(
                        new Property("frameRate", "Frames per second", DECIMAL),
                        new Property("videoCodec", "Video codec", STRING),
                        new Property("audioCodec", "Audio codec", STRING))),

                type("audio", "Audio", null, List.of("audio/*"), List.of("duration", "transcribable", "convertibleToAudio"), List.of(
                        new Property("sampleRate", "Samples per second", INTEGER),
                        new Property("channels", "Number of channels", INTEGER),
                        new Property("codec", "Codec", STRING))),

                type("text", "Text", null, List.of("text/*"), List.of("convertibleToText"), List.of(
                        new Property("encoding", "Character encoding", STRING),
                        new Property("language", "Detected language", STRING))),
                type("subtitles", "Subtitles or captions: text cues placed in time", "text", List.of(
                        "application/x-subrip", "text/vtt"), List.of("timed"), List.of()),
                type("structured", "Structured text: JSON, CSV, XML", "text", List.of(
                        "application/json", "text/csv", "application/xml", "text/xml"), List.of(), List.of()),

                type("document", "A laid-out, paged document", null, List.of(), List.of("paged", "convertibleToDocument"), List.of(
                        new Property("title", "Title", STRING),
                        new Property("author", "Author", STRING))),
                type("pdf", "A PDF document", "document", List.of("application/pdf"), List.of(), List.of()),
                type("office", "An office document: word processing, presentation or spreadsheet", "document", List.of(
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
                conversion("convertibleToImage", "imageConversions", "image"),
                conversion("convertibleToVideo", "videoConversions", "video"),
                conversion("convertibleToAudio", "audioConversions", "audio"),
                conversion("convertibleToText", "textConversions", "text"),
                conversion("convertibleToDocument", "documentConversions", "document"),
                new Link(List.of(
                        new Perspective("video", "keyframes", "Frames chosen to show the video's content", 0, null),
                        new Perspective("raster", "keyframeOf", "The video this frame was taken from", 0, 1)), List.of(
                        new Property("offsetMs", "Where in the video, in milliseconds", INTEGER, REQUIRED),
                        new Property("sceneScore", "How much the scene changed here", DECIMAL))),
                new Link(List.of(
                        new Perspective("video", "posterFrame", "The frame the system chose to stand for the video", 0, 1),
                        new Perspective("raster", "posterFrameOf", "The video this frame stands for", 0, 1)), List.of(
                        new Property("offsetMs", "Where in the video, in milliseconds, if taken from it", INTEGER))),
                new Link(List.of(
                        new Perspective("transcribable", "transcripts", "What was said, as text", 0, null),
                        new Perspective("text", "transcriptOf", "What this transcribes", 0, 1)), List.of(
                        new Property("language", "The transcript's language", STRING, REQUIRED))),
                new Link(List.of(
                        new Perspective("video", "captions", "Text to show over the video", 0, null),
                        new Perspective("subtitles", "captionsFor", "The video these captions are for", 0, 1)), List.of(
                        new Property("language", "The captions' language", STRING, REQUIRED),
                        new Property("kind", "Subtitles, or captions for the deaf and hard of hearing (SDH)", STRING))),
                new Link(List.of(
                        new Perspective("paged", "pageRenders", "Pages rendered as images", 0, null),
                        new Perspective("raster", "pageRenderOf", "What this is a page of", 0, 1)), List.of(
                        new Property("page", "Which page, from 1", INTEGER, REQUIRED))),
                new Link(List.of(
                        new Perspective("video", "audioTracks", "The video's audio tracks, on their own", 0, null),
                        new Perspective("audio", "audioTrackOf", "The video this track came from", 0, 1)), List.of(
                        new Property("track", "Which track, from 1", INTEGER, REQUIRED),
                        new Property("language", "The track's language", STRING))),
                new Link(List.of(
                        new Perspective("image", "crops", "Regions cut from the image", 0, null),
                        new Perspective("raster", "cropOf", "The image this region was cut from", 0, 1)), List.of(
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
