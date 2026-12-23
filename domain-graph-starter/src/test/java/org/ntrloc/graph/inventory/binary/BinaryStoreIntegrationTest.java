/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.graph.inventory.binary.TestBinaries.SEEDED;

// Covers BinaryStore.store()/retrieve()/getBinary(ies)() end-to-end against
// the real block-device storage adapter configured for tests (see application.yml's
// binary.storage.block.location) -- store() and the storage adapter are tested together
// deliberately, since store()'s own correctness (computing the right hash, writing through the
// adapter, then keying the DB row on that hash) can't be verified without a real adapter round
// trip. BinaryContentEvent.Created publishing -- once on a fresh insert, not at all on a dedup hit --
// is instead covered by BinaryContentEventPublishingIntegrationTest, in this same package: a plain,
// manually-registered listener bean, not @RecordApplicationEvents (which showed unexplained
// cross-test pollution when tried inside this file's own 15-test class) and not job-table row counts
// (which race Flowable's async job executor for any claim spanning two separate actions).
class BinaryStoreIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private BinaryStore binaryStore;

    @Autowired
    private BinaryWriteService binaryWrite;

    @Autowired
    private JdbcClient jdbcClient;

    private static String sha256Hex(byte[] content) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(content));
    }

    @Test
    void store_thenRetrieve_returnsTheSameBytes() throws Exception {
        byte[] content = ("hello world " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);

        UUID id = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));

        var retrieved = binaryStore.retrieve(id).orElseThrow();
        assertThat(retrieved.stream().readAllBytes()).isEqualTo(content);
        assertThat(retrieved.info().length()).isEqualTo(content.length);
        assertThat(retrieved.info().sha256()).isEqualTo(sha256Hex(content));
    }

    // Bigger than store()'s own 8192-byte read buffer, so this exercises the multi-read loop
    // rather than a single read() call.
    @Test
    void store_forContentLargerThanOneBufferChunk_isWrittenAndReadBackIntact() throws Exception {
        byte[] content = new byte[8192 * 3 + 100];
        new java.util.Random(42).nextBytes(content);

        UUID id = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));

        var retrieved = binaryStore.retrieve(id).orElseThrow();
        assertThat(retrieved.stream().readAllBytes()).isEqualTo(content);
    }

    @Test
    void store_forIdenticalContentTwice_returnsTheSameId_contentIsDeduplicatedByHash() throws Exception {
        byte[] content = ("duplicate content " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);

        UUID firstId = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));
        UUID secondId = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));

        assertThat(secondId).isEqualTo(firstId);
    }

    @Test
    void store_whenTheSourceStreamErrors_abandonsTheWriterAndPropagatesTheException() {
        InputStream failingContent = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("simulated read failure");
            }
        };

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> binaryWrite.store(SEEDED, failingContent))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("simulated read failure");
    }

    @Test
    void retrieve_forAnUnknownId_returnsEmpty() throws Exception {
        assertThat(binaryStore.retrieve(UUID.randomUUID())).isEmpty();
    }

    @Test
    void getBinary_forAnUnknownId_returnsEmpty() {
        assertThat(binaryStore.getBinary(UUID.randomUUID())).isEmpty();
    }

    @Test
    void getBinary_returnsTheStoredMetadata() throws Exception {
        byte[] content = ("metadata test " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);

        UUID id = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));

        var property = binaryStore.getBinary(id).orElseThrow();
        assertThat(property.id()).isEqualTo(id);
        assertThat(property.length()).isEqualTo(content.length);
        assertThat(property.sha256()).isEqualTo(sha256Hex(content));
    }

    // Decided by the store from the bytes as they pass, not by the storage adapter. The tracks are past the first of
    // store()'s 8192-byte reads, so this also checks that what detection sees spans reads.
    @Test
    void store_recordsWhatTheContentIs_fromItsFirstBytes() throws Exception {
        byte[] padding = new byte[20_000];
        new java.util.Random().nextBytes(padding);
        byte[] audio = Mp4Bytes.file(Mp4Bytes.ftyp("isom", "isom", "iso2", "mp41"), Mp4Bytes.box("free", padding),
                Mp4Bytes.moov("soun"), Mp4Bytes.mdat(50_000));
        byte[] video = Mp4Bytes.file(Mp4Bytes.ftyp("isom", "isom", "iso2", "avc1", "mp41"), Mp4Bytes.box("free", padding),
                Mp4Bytes.moov("vide", "soun"), Mp4Bytes.mdat(50_000));

        UUID audioId = binaryWrite.store(SEEDED, new ByteArrayInputStream(audio));
        UUID videoId = binaryWrite.store(SEEDED, new ByteArrayInputStream(video));

        assertThat(binaryStore.getBinary(audioId).orElseThrow().mimeType()).isEqualTo("audio/mp4");
        assertThat(binaryStore.getBinary(videoId).orElseThrow().mimeType()).isEqualTo("video/mp4");
    }

    @Test
    void getBinaries_forAnEmptyCollection_returnsAnEmptyMap() {
        assertThat(binaryStore.getBinaries(Set.of())).isEmpty();
    }

    @Test
    void getBinaries_returnsEveryRequestedIdThatExists() throws Exception {
        UUID id1 = binaryWrite.store(SEEDED, new ByteArrayInputStream(
                ("content-a-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));
        UUID id2 = binaryWrite.store(SEEDED, new ByteArrayInputStream(
                ("content-b-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));
        UUID unknownId = UUID.randomUUID();

        Map<UUID, BinaryRecord> found = binaryStore.getBinaries(Set.of(id1, id2, unknownId));

        assertThat(found).containsOnlyKeys(id1, id2);
    }

    @Test
    void getBinaries_acceptsAListDirectlyWithoutCopying() throws Exception {
        UUID id = binaryWrite.store(SEEDED, new ByteArrayInputStream(
                ("content-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));

        Map<UUID, BinaryRecord> found = binaryStore.getBinaries(List.of(id));

        assertThat(found).containsOnlyKeys(id);
    }

    // parseMetadata()'s catch block has no real write path that reaches it -- store() always writes
    // a well-shaped object (see metadataJson()), so the only way to exercise the parse-failure branch
    // is to put a wrong-shape-but-syntactically-valid JSON value there directly, after the fact. A
    // JSON array, not literally invalid text: Postgres's jsonb column type rejects malformed JSON
    // outright at the SQL level, so "invalid JSON" here has to mean "valid JSON, wrong shape for
    // Map.class" instead. Exists as a defensive fallback, not a documented possibility.
    @Test
    void getBinary_whenMetadataIsNotAJsonObject_returnsNullMetadataInsteadOfThrowing() throws Exception {
        UUID id = binaryWrite.store(SEEDED, new ByteArrayInputStream(
                ("content-" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));
        jdbcClient.sql("UPDATE register_binary SET metadata = '[1, 2, 3]'::jsonb WHERE id = :id")
                .param("id", id)
                .update();

        var property = binaryStore.getBinary(id).orElseThrow();

        assertThat(property.metadata()).isNull();
    }

    // metadataJson() mirrors the real columns into metadata so filter/sort/facet resolution can read
    // any intrinsic binary fact through one uniform mechanism (see the DDL's own comment on
    // register_binary, and design-notes section 8). This proves the mirror actually lands in the shape
    // that resolution will expect: length, mimeType, and a nested hashes object.
    @Test
    void store_mirrorsLengthMimeTypeAndHashesIntoMetadata() throws Exception {
        byte[] content = ("metadata shape test " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);

        UUID id = binaryWrite.store(SEEDED, new ByteArrayInputStream(content));

        var property = binaryStore.getBinary(id).orElseThrow();
        assertThat(property.metadata()).isNotNull();
        assertThat(((Number) property.metadata().get("length")).longValue()).isEqualTo(content.length);
        assertThat(property.metadata()).containsKey("mimeType");
        @SuppressWarnings("unchecked")
        var hash = (Map<String, Object>) property.metadata().get("hash");
        assertThat(hash).containsEntry("sha256", sha256Hex(content));
        assertThat(hash).containsEntry("md5", property.md5());
    }

    // A real upload can't be made to produce two matching hashes with a different length -- that
    // would require an actual hash collision. This drives the constraint directly instead, proving
    // the roots' compound unique (sha256, md5, length) is genuinely three-column: a length mismatch is a
    // distinct row (the case the constraint exists to catch -- see the DDL's own comment), while an
    // exact repeat of all three is still deduplicated exactly as a single-column sha256 key would be.
    @Test
    void insertingBinaryContent_deduplicatesOnlyWhenSha256AndMd5AndLengthAllMatch() {
        String sha256 = "same-hash-" + UUID.randomUUID();
        String md5 = "same-md5-" + UUID.randomUUID();

        UUID firstId = insertBinaryContentRow(sha256, md5, 100);
        UUID differentLengthId = insertBinaryContentRow(sha256, md5, 200);
        UUID repeatOfFirstId = insertBinaryContentRow(sha256, md5, 100);

        assertThat(differentLengthId).isNotEqualTo(firstId);
        assertThat(repeatOfFirstId).isEqualTo(firstId);
    }

    private UUID insertBinaryContentRow(String sha256, String md5, long length) {
        return jdbcClient.sql("""
                INSERT INTO register_binary (sha256, md5, mime_type, binary_type_id, length, metadata, origin, production)
                VALUES (:sha256, :md5, 'text/plain', (SELECT id FROM schema_binary_type WHERE name = 'text'), :length, '{}'::jsonb, 'SYSTEM', '{"tool": "test fixture"}'::jsonb)
                ON CONFLICT (sha256, md5, length) WHERE made_from IS NULL DO UPDATE SET sha256 = EXCLUDED.sha256
                RETURNING id
                """)
                .param("sha256", sha256)
                .param("md5", md5)
                .param("length", length)
                .query(UUID.class)
                .single();
    }
}
