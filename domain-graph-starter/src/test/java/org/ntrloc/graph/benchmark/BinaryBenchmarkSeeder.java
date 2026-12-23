/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.benchmark;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.ntrloc.graph.configuration.schema.binarytype.BinaryLinkPerspective;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryLinkType;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryPropertyDefinition;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchema;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryType;
import org.springframework.jdbc.core.simple.JdbcClient;

// Seeds binaries for the benchmark straight into the binary register with SQL (docs/ntrloc-binary-space-plan.md §7,
// phase 7): the volume is what's measured, and the write path has functional tests of its own. Only records: no
// content is stored, so no files are written and nothing here may be fetched. Per video, as the media processor would
// make them: 6 keyframes (offsetMs, sceneScore), a poster frame and 3 conversions, each linked to it.
final class BinaryBenchmarkSeeder {

    static final int KEYFRAMES = 6;
    static final int CONVERSIONS = 3;

    private final JdbcClient jdbc;
    private final BinarySchema schema;
    private final UUID uploaderId;

    BinaryBenchmarkSeeder(JdbcClient jdbc, BinarySchema schema, UUID uploaderId) {
        this.jdbc = jdbc;
        this.schema = schema;
        this.uploaderId = uploaderId;
    }

    // Videos number `from` (inclusive) to `to` (exclusive), uploaded by the uploader: their ids, in that order. Each has
    // its own content, by its number, so none is taken for another.
    List<UUID> videos(int from, int to) {
        UUID video = type("video");
        List<UUID> ids = jdbc.sql("""
                        INSERT INTO register_binary (sha256, md5, mime_type, binary_type_id, length, metadata, origin, created_by)
                        SELECT encode(sha256(convert_to('bench-video-' || g, 'UTF8')), 'hex'), md5('bench-video-' || g), 'video/mp4',
                               :type, 2, '{"length": 2, "mimeType": "video/mp4"}', 'PERSON', :uploader
                        FROM generate_series(:from, :to - 1) g
                        ORDER BY g
                        RETURNING id
                        """)
                .param("type", video).param("uploader", uploaderId).param("from", from).param("to", to)
                .query(UUID.class).list();
        jdbc.sql("INSERT INTO %s (register_binary_id, properties) SELECT id, '{}' FROM unnest(CAST(:ids AS uuid[])) id"
                        .formatted(typeTable(video)))
                .param("ids", ids.toArray(UUID[]::new)).update();
        return ids;
    }

    // Each video's keyframes, poster frame and conversions, linked to it.
    void derivatives(List<UUID> videos) {
        UUID[] roots = videos.toArray(UUID[]::new);
        UUID raster = type("raster");
        derive(roots, KEYFRAMES, raster, "image/jpeg", "keyframes",
                "jsonb_build_object(:offsetMs, d.n * 10000, :sceneScore, 0.5)", Map.of("offsetMs", "offsetMs", "sceneScore", "sceneScore"));
        derive(roots, 1, raster, "image/jpeg", "posterFrame", "jsonb_build_object(:offsetMs, 5000)", Map.of("offsetMs", "offsetMs"));
        derive(roots, CONVERSIONS, type("video"), "video/mp4", "videoConversions", "'{}'::jsonb", Map.of());
    }

    // `count` binaries made from each root, of this type, each linked to its root through the root's perspective
    // `perspective`, the link's properties built by `properties` (SQL over d.n, the derivative's number from 1, with
    // the link properties named in `propertyParams` as parameters holding their ids).
    private void derive(UUID[] roots, int count, UUID typeId, String mimeType, String perspective, String properties,
                        Map<String, String> propertyParams) {
        BinaryLinkType linkType = schema.linkTypes().stream()
                .filter(l -> l.perspectives().stream().anyMatch(p -> p.name().equals(perspective))).findFirst().orElseThrow();
        BinaryLinkPerspective rootEnd = linkType.perspectives().stream().filter(p -> p.name().equals(perspective)).findFirst().orElseThrow();
        BinaryLinkPerspective derivedEnd = linkType.perspectives().stream().filter(p -> !p.equals(rootEnd)).findFirst().orElse(rootEnd);
        var sql = jdbc.sql("""
                        WITH d AS (
                            SELECT gen_random_uuid() AS id, gen_random_uuid() AS link_id, r.id AS root, n
                            FROM unnest(CAST(:roots AS uuid[])) r(id), generate_series(1, :count) n
                        ), binaries AS (
                            INSERT INTO register_binary (id, sha256, md5, mime_type, binary_type_id, length, metadata, origin, production, made_from)
                            SELECT id, encode(sha256(convert_to(id::text, 'UTF8')), 'hex'), md5(id::text), :mimeType, :type, 2,
                                   jsonb_build_object('length', 2, 'mimeType', :mimeType), 'SYSTEM', '{"tool": "benchmark"}', root
                            FROM d
                        ), typed AS (
                            INSERT INTO %s (register_binary_id, properties) SELECT id, '{}' FROM d
                        ), links AS (
                            INSERT INTO register_binary_binary_link (id, link_definition_id) SELECT link_id, :linkType FROM d
                        ), ends AS (
                            INSERT INTO register_binary_binary_link_perspective (register_binary_link_id, perspective_id, register_binary_id)
                            SELECT link_id, :rootEnd, root FROM d
                            UNION ALL
                            SELECT link_id, :derivedEnd, id FROM d
                        )
                        INSERT INTO %s (register_binary_link_id, properties) SELECT d.link_id, %s FROM d
                        """.formatted(typeTable(typeId), linkTable(linkType.id()), properties))
                .param("roots", roots).param("count", count).param("mimeType", mimeType).param("type", typeId)
                .param("linkType", linkType.id()).param("rootEnd", rootEnd.id()).param("derivedEnd", derivedEnd.id());
        for (var param : propertyParams.entrySet()) {
            sql = sql.param(param.getKey(), propertyId(linkType, param.getValue()).toString());
        }
        sql.update();
    }

    private UUID type(String name) {
        return schema.type(name).map(BinaryType::id).orElseThrow();
    }

    private UUID propertyId(BinaryLinkType linkType, String name) {
        return schema.propertiesOf(linkType).stream().filter(p -> p.name().equals(name)).map(BinaryPropertyDefinition::id).findFirst()
                .orElseThrow();
    }

    // As BinaryStore.typeTableName and BinaryBinaryLinkStore.linkTableName name them.
    private static String typeTable(UUID binaryTypeId) {
        return "register_binary_" + binaryTypeId.toString().replace("-", "_");
    }

    private static String linkTable(UUID linkTypeId) {
        return "register_binary_binary_link_" + linkTypeId.toString().replace("-", "");
    }
}
