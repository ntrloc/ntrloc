package org.ntrloc.graph.db.partition.binary;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.ntrloc.graph.projection.UserInfo;
import org.springframework.lang.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.Function;

/**
 * A binary as a projection returns it: its type, content facts (mime type, length, hash), where it came from, the
 * properties asked for and the links followed, by perspective name.
 *
 * @param url where to fetch its content: an address through what holds it (docs/ntrloc-binary-space-plan.md §10, 6d),
 *            set by whoever composed the projection (withUrls); Binary Read leaves it unset, not knowing the address
 * @param properties the properties asked for, as item properties and their groups are: those its binary type declares, by
 *                   name, beside the groups {@value #EXTRACTED} (what extraction read off the content, as it found it)
 *                   and {@value #CALCULATED} (what extraction worked out from that); left out when there are none
 * @param links      the binary links followed, by perspective name; left out when none were
 */
public record ProjectedBinary(UUID binaryId, String binaryType, @Nullable String mimeType, long length, Hash hash,
                              @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable String url,
                              ProjectedBinaryProvenance provenance, Instant createdAt,
                              @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Object> properties,
                              @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, List<ProjectedBinaryLink>> links) {

    /** The group of what extraction read off the content; a binary type can't declare a property by this name. */
    public static final String EXTRACTED = "extracted";
    /** The group of what extraction worked out from that. */
    public static final String CALCULATED = "calculated";

    /** The content's hashes, which together with its length identify it. */
    public record Hash(String sha256, String md5) {}

    /** This binary and every binary reached from it through its links, each with the url `urlOf` gives its id. */
    public ProjectedBinary withUrls(Function<UUID, String> urlOf) {
        Map<String, List<ProjectedBinaryLink>> linked = new LinkedHashMap<>();
        links.forEach((name, list) -> linked.put(name, list.stream()
                .map(link -> new ProjectedBinaryLink(link.linkId(), link.properties(), link.createdAt(), link.binary().withUrls(urlOf)))
                .toList()));
        return new ProjectedBinary(binaryId, binaryType, mimeType, length, hash, urlOf.apply(binaryId), provenance, createdAt, properties,
                linked);
    }

    /** Who uploaded this binary and those reached from it, for withUploaders to resolve. */
    public Set<UUID> uploaderIds() {
        Set<UUID> ids = new HashSet<>();
        if (provenance.uploaderId() != null) ids.add(provenance.uploaderId());
        links.values().forEach(list -> list.forEach(link -> ids.addAll(link.binary().uploaderIds())));
        return ids;
    }

    /** This binary and those reached from it, each person's upload naming who uploaded it (users by id). */
    public ProjectedBinary withUploaders(Map<UUID, UserInfo> users) {
        Map<String, List<ProjectedBinaryLink>> linked = new LinkedHashMap<>();
        links.forEach((name, list) -> linked.put(name, list.stream()
                .map(link -> new ProjectedBinaryLink(link.linkId(), link.properties(), link.createdAt(), link.binary().withUploaders(users)))
                .toList()));
        UserInfo uploader = provenance.uploaderId() == null ? null : users.get(provenance.uploaderId());
        return new ProjectedBinary(binaryId, binaryType, mimeType, length, hash, url, provenance.withUploader(uploader), createdAt,
                properties, linked);
    }
}
