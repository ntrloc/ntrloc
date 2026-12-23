/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;


import org.ntrloc.graph.inventory.binary.projection.ProjectedBinary;
import org.ntrloc.graph.configuration.schema.binarytype.BinaryTypeTables;
import org.ntrloc.graph.inventory.binary.storage.BinaryContentInfo;
import org.ntrloc.graph.inventory.binary.storage.BinaryStorageAdapter;
import org.ntrloc.graph.inventory.binary.storage.HashingBinaryDataWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Binary content: uploaded bytes (behind a storage adapter), stored once per distinct content and shared
// by every item that attaches it, plus their extracted metadata. Internal to the binary subsystem: callers use
// BinaryReadService and BinaryWriteService (docs/ntrloc-binary-space-plan.md §4).
@Component
@DependsOnDatabaseInitialization
class BinaryStore implements BinaryStoreReader, BinaryStoreWriter, BinaryTypeTables {

    private static final Logger LOG = LoggerFactory.getLogger(BinaryStore.class);

    private static final String COL_SHA256 = "sha256";
    private static final String COL_LENGTH = "length";
    private static final String COL_METADATA = "metadata";
    // A binary's fields document has five top-level keys: hash, length, mimeType, and the groups extraction fills,
    // "extracted" (read off the content) and "calculated" (worked out from that), as projections name them. What an
    // extractor finds always lands inside one of the two.

    private final JdbcClient jdbcClient;
    private final BinaryStorageAdapter storageAdapter;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final BinaryDynamicPropertyRegistrar dynamicPropertyRegistrar;
    private final TransactionTemplate transaction;
    private final ContentTypeDetector contentTypes = new ContentTypeDetector();

    BinaryStore(JdbcClient jdbcClient, BinaryStorageAdapter storageAdapter, ObjectMapper objectMapper,
                ApplicationEventPublisher eventPublisher, BinaryDynamicPropertyRegistrar dynamicPropertyRegistrar,
                PlatformTransactionManager transactionManager) {
        this.jdbcClient = jdbcClient;
        this.storageAdapter = storageAdapter;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
        this.dynamicPropertyRegistrar = dynamicPropertyRegistrar;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // Plain blocking read/write loop: content.read(buffer) only returns once the servlet
    // container has bytes ready, and writer.write(...) only returns once they're flushed to the
    // underlying storage adapter's own stream -- the chunk size here is just a read buffer size,
    // not a memory ceiling, since nothing is retained once written beyond the first
    // ContentTypeDetector.HEAD_BYTES, kept to tell what the content is. This has the same
    // memory-bounded property the old reactive version built by hand (publishOn(..., 1) +
    // doOnNext), for free, because a blocking read naturally can't race ahead of the write it's
    // feeding.
    private static final int READ_BUFFER_SIZE = 8192;

    // The mime type is decided here, from the bytes as they pass, not by the storage adapter: what the content is
    // doesn't depend on where it's kept, and an adapter (S3, ...) needn't be able to read back what it stored.
    @Override
    public UUID store(BinaryProvenance provenance, InputStream content, Function<String, UUID> binaryTypeOf) throws IOException {
        InsertResult result = write(provenance, content, binaryTypeOf);
        if (result.inserted()) {
            eventPublisher.publishEvent(new BinaryContentEvent.Created(result.id()));
        } else if (!result.extracted()) {
            eventPublisher.publishEvent(new BinaryContentEvent.Reused(result.id()));
        }
        return result.id();
    }

    @Override
    public Stored storeQuietly(BinaryProvenance provenance, InputStream content, Function<String, UUID> binaryTypeOf) throws IOException {
        InsertResult result = write(provenance, content, binaryTypeOf);
        return new Stored(result.id(), result.inserted(), result.extracted());
    }

    @Override
    public Optional<UUID> rootWithContent(String sha256, String md5, long length) {
        return jdbcClient.sql("SELECT id FROM register_binary WHERE sha256 = :sha256 AND md5 = :md5 AND length = :length AND made_from IS NULL")
                .param(COL_SHA256, sha256).param("md5", md5).param(COL_LENGTH, length).query(UUID.class).optional();
    }

    @Override
    public Optional<UUID> received(String source, String originBinaryId) {
        return jdbcClient.sql("""
                SELECT id FROM register_binary WHERE production -> 'parameters' ->> 'peering.originBinaryId' = :id
                AND production -> 'parameters' ->> 'peering.source' = :source LIMIT 1
                """).param("id", originBinaryId).param("source", source).query(UUID.class).optional();
    }

    private InsertResult write(BinaryProvenance provenance, InputStream content, Function<String, UUID> binaryTypeOf) throws IOException {
        HashingBinaryDataWriter writer = storageAdapter.openWriter();
        try {
            byte[] buffer = new byte[READ_BUFFER_SIZE];
            byte[] head = new byte[ContentTypeDetector.HEAD_BYTES];
            int headLength = 0;
            int bytesRead;
            while ((bytesRead = content.read(buffer)) != -1) {
                if (headLength < head.length) {
                    int kept = Math.min(bytesRead, head.length - headLength);
                    System.arraycopy(buffer, 0, head, headLength, kept);
                    headLength += kept;
                }
                writer.write(bytesRead == buffer.length ? buffer : java.util.Arrays.copyOf(buffer, bytesRead));
            }
            BinaryContentInfo info = storageAdapter.close(writer);
            info.setMimeType(contentTypes.detect(head, headLength));
            return insert(info, binaryTypeOf.apply(info.getMimeType()), provenance);
        } catch (IOException | RuntimeException e) {
            storageAdapter.abandon(writer);
            throw e;
        }
    }

    // (xmax = 0) is Postgres's own idiom for "did this INSERT actually insert, or hit the ON CONFLICT
    // branch" -- xmax is unset (0) on a freshly inserted row, non-zero on one touched by the UPDATE.
    // BinaryContentEvent.Created only fires on a genuine fresh insert, never on a dedup hit: two
    // uploads of identical bytes racing each other still only let one of them observe xmax = 0,
    // since Postgres locks the row during the upsert -- the same guarantee a bespoke job-tracking
    // check would otherwise need to provide. Nothing transactional calls this method, so the insert's own
    // transaction has committed by the time the event is published.
    // A dedup hit on content with no extracted metadata yet publishes BinaryContentEvent.Reused instead, so uploading the
    // same file again gives it another chance at extraction.
    //
    // Only roots are shared by content (the partial unique index covers made_from IS NULL): a binary made from another
    // is always inserted. A new binary's record in its type's table is inserted by the same statement, so the two can't
    // disagree. A dedup hit inserts nothing there, and keeps its type and provenance.
    private record InsertResult(UUID id, boolean inserted, boolean extracted) {}

    private static final String INSERT_BINARY_SQL = """
            WITH upserted AS (
                INSERT INTO register_binary (sha256, md5, mime_type, binary_type_id, length, metadata, origin, created_by, production, made_from)
                VALUES (:sha256, :md5, :mimeType, :binaryTypeId, :length, :metadata::jsonb, :origin, :createdBy, :production::jsonb, :madeFrom)
                ON CONFLICT (sha256, md5, length) WHERE made_from IS NULL DO UPDATE SET sha256 = EXCLUDED.sha256
                RETURNING id, (xmax = 0) AS inserted, (metadata -> 'extracted' IS NOT NULL) AS extracted
            ), typed AS (
                INSERT INTO %s (register_binary_id, properties)
                SELECT id, '{}'::jsonb FROM upserted WHERE inserted
            )
            SELECT id, inserted, extracted FROM upserted
            """;

    // The insert and its type's discovered-property counts commit together, before the event is published.
    private InsertResult insert(BinaryContentInfo info, UUID binaryTypeId, BinaryProvenance provenance) {
        Map<String, Object> fields = fields(info);
        return transaction.execute(_ -> {
            InsertResult inserted = upsert(info, fields, binaryTypeId, provenance);
            if (inserted.inserted()) dynamicPropertyRegistrar.onStored(binaryTypeId, fields);
            return inserted;
        });
    }

    private InsertResult upsert(BinaryContentInfo info, Map<String, Object> fields, UUID binaryTypeId, BinaryProvenance provenance) {
        return jdbcClient.sql(INSERT_BINARY_SQL.formatted(typeTableName(binaryTypeId)))
                .param(COL_SHA256, info.getSha256Hash())
                .param("md5", info.getMd5Hash())
                .param("mimeType", info.getMimeType())
                .param("binaryTypeId", binaryTypeId)
                .param(COL_LENGTH, info.getLength())
                .param(COL_METADATA, objectMapper.writeValueAsString(fields))
                .param("origin", provenance instanceof BinaryProvenance.UploadedBy ? ORIGIN_PERSON : ORIGIN_SYSTEM)
                .param("createdBy", provenance instanceof BinaryProvenance.UploadedBy(UUID userId) ? userId : null)
                .param("production", provenance instanceof BinaryProvenance.MadeBySystem made ? productionJson(made) : null)
                .param("madeFrom", provenance instanceof BinaryProvenance.MadeBySystem made ? made.madeFrom() : null)
                .query((rs, _) -> new InsertResult(rs.getObject("id", UUID.class), rs.getBoolean("inserted"),
                        rs.getBoolean("extracted")))
                .single();
    }

    // Mirrors sha256/md5/length/mimeType into the binary's own fields document (alongside, once
    // extracted, the "extracted"/"calculated" groups updateMetadata below writes) so filter/sort/facet
    // resolution has one uniform mechanism for every intrinsic binary fact, real-column-backed or not
    // -- see docs/ntrloc-dynamic-properties-design-notes.md section 8. Safe to write once, here,
    // alongside the real columns: these four values are write-once, and register_binary rows are never
    // updated after this insert (except by updateMetadata's own later, narrower field replacement).
    private static Map<String, Object> fields(BinaryContentInfo info) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put(COL_LENGTH, info.getLength());
        if (info.getMimeType() != null) fields.put("mimeType", info.getMimeType());
        fields.put("hash", Map.of(COL_SHA256, info.getSha256Hash(), "md5", info.getMd5Hash()));
        return fields;
    }

    @Override
    public Optional<BinaryContentStream> retrieve(UUID id) throws IOException {
        var info = getBinary(id);
        if (info.isEmpty()) return Optional.empty();
        var obj = info.get();
        InputStream stream = storageAdapter.openReader(obj.sha256(), obj.md5(), obj.length());
        return Optional.of(new BinaryContentStream(obj, stream));
    }

    @Override
    public Optional<BinaryRecord> getBinary(UUID id) {
        return jdbcClient.sql("""
                SELECT id, sha256, md5, mime_type, binary_type_id, length, metadata::text, origin, created_by, production::text, made_from, created_at
                FROM register_binary WHERE id = :id
                """)
                .param("id", id)
                .query((rs, _) -> mapRow(rs))
                .optional();
    }

    @Override
    public Map<UUID, BinaryRecord> getBinaries(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        List<UUID> idList = ids instanceof List ? (List<UUID>) ids : List.copyOf(ids);
        return jdbcClient.sql("""
                SELECT id, sha256, md5, mime_type, binary_type_id, length, metadata::text, origin, created_by, production::text, made_from, created_at
                FROM register_binary WHERE id IN (:ids)
                """)
                .param("ids", idList)
                .query((rs, _) -> mapRow(rs))
                .list()
                .stream()
                .collect(Collectors.toMap(BinaryRecord::id, obj -> obj));
    }

    private BinaryRecord mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        String metadataJson = rs.getString(COL_METADATA);
        Map<String, Object> metadata = parseMetadata(metadataJson);
        return new BinaryRecord(
                rs.getObject("id", UUID.class),
                rs.getString(COL_SHA256),
                rs.getString("md5"),
                rs.getString("mime_type"),
                rs.getObject("binary_type_id", UUID.class),
                rs.getLong(COL_LENGTH),
                metadata,
                provenance(rs.getString("origin"), rs.getObject("created_by", UUID.class), rs.getString("production"),
                        rs.getObject("made_from", UUID.class)),
                rs.getObject("created_at", OffsetDateTime.class).toInstant()
        );
    }

    private static final String ORIGIN_PERSON = "PERSON";
    private static final String ORIGIN_SYSTEM = "SYSTEM";

    private String productionJson(BinaryProvenance.MadeBySystem made) {
        Map<String, Object> production = new LinkedHashMap<>();
        production.put("tool", made.tool());
        if (made.version() != null) production.put("version", made.version());
        if (made.profile() != null) production.put("profile", made.profile());
        if (!made.parameters().isEmpty()) production.put("parameters", made.parameters());
        return objectMapper.writeValueAsString(production);
    }

    private BinaryProvenance provenance(String origin, UUID createdBy, String productionJson, UUID madeFrom) {
        if (ORIGIN_PERSON.equals(origin)) return new BinaryProvenance.UploadedBy(createdBy);
        Map<String, Object> production = asMap(parseMetadata(productionJson));
        return new BinaryProvenance.MadeBySystem((String) production.get("tool"), (String) production.get("version"),
                (String) production.get("profile"), asMap(production.get("parameters")), madeFrom);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMetadata(String json) {
        if (json == null) return null;
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            LOG.warn("Failed to parse binary metadata JSON", e);
            return null;
        }
    }

    // Replaces (not merges) the "extracted"/"calculated" groups of a binary's stored fields with a
    // freshly (re-)extracted result -- extracted is what the media processor read directly off the
    // file, derived is what it worked out from that (stored as "calculated"). Diffs the change against what was
    // there before, and reconciles the dynamic-property registry accordingly -- see
    // docs/ntrloc-dynamic-properties-design-notes.md section 10. The one write path for both first
    // extraction and any future re-extraction; there is no separate "first time" method, since the
    // diff against an empty prior value already behaves correctly as "everything is newly added."
    // No-op if the binary content row doesn't exist.
    //
    // FOR UPDATE locks the row for the rest of this transaction -- two concurrent re-extractions of
    // the same shared register_binary row (the actual race design-notes section 8 left as an open
    // "cache vs. record" question) at least can't interleave their own read-diff-write sequence here;
    // the second waits for the first's transaction to commit before reading. That's a narrower
    // guarantee than a real answer to the cache-vs-record question -- it just stops one specific,
    // avoidable lost-update within a single call, not the broader "which extraction result should
    // win" policy question.
    //
    // The known properties replace the binary's record in its type's table the same way.
    @Override
    @Transactional
    public void updateMetadata(UUID binaryContentId, Map<UUID, Object> known, Map<String, Object> extracted,
                               Map<String, Object> derived) {
        record Current(String metadata, UUID binaryTypeId) {}
        Current current = jdbcClient.sql("SELECT metadata::text, binary_type_id FROM register_binary WHERE id = :id FOR UPDATE")
                .param("id", binaryContentId)
                .query((rs, _) -> new Current(rs.getString(1), rs.getObject(2, UUID.class)))
                .optional()
                .orElse(null);
        if (current == null) return;

        Map<String, Object> knownJson = new LinkedHashMap<>();
        known.forEach((propertyId, value) -> knownJson.put(propertyId.toString(), value));
        jdbcClient.sql("UPDATE %s SET properties = :properties::jsonb WHERE register_binary_id = :id".formatted(typeTableName(current.binaryTypeId())))
                .param("properties", objectMapper.writeValueAsString(knownJson))
                .param("id", binaryContentId)
                .update();

        Map<String, Object> oldFields = parseMetadata(current.metadata());

        Map<String, Object> newFields = new LinkedHashMap<>(oldFields);
        newFields.put(BinaryRecord.EXTRACTED, extracted);
        newFields.put(BinaryRecord.CALCULATED, derived);

        jdbcClient.sql("UPDATE register_binary SET metadata = :metadata::jsonb WHERE id = :id")
                .param(COL_METADATA, objectMapper.writeValueAsString(newFields))
                .param("id", binaryContentId)
                .update();

        dynamicPropertyRegistrar.onMetadataChanged(current.binaryTypeId(), oldFields, newFields);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    @Override
    public void lock(Collection<UUID> binaryIds) {
        if (binaryIds.isEmpty()) return;
        jdbcClient.sql("SELECT id FROM register_binary WHERE id IN (:ids) ORDER BY id FOR UPDATE")
                .param("ids", List.copyOf(binaryIds))
                .query(UUID.class).list();
    }

    @Override
    public Map<UUID, Object> knownProperties(UUID binaryId) {
        UUID typeId = jdbcClient.sql("SELECT binary_type_id FROM register_binary WHERE id = :id")
                .param("id", binaryId).query(UUID.class).optional().orElse(null);
        if (typeId == null) return Map.of();
        String json = jdbcClient.sql("SELECT properties::text FROM %s WHERE register_binary_id = :id".formatted(typeTableName(typeId)))
                .param("id", binaryId).query(String.class).optional().orElse(null);
        Map<UUID, Object> known = new HashMap<>();
        asMap(parseMetadata(json)).forEach((key, value) -> known.put(UUID.fromString(key), value));
        return known;
    }

    // One table per binary type, as item types have: the binary's record there holds its known properties, keyed by
    // property id. Named by the type's id, so renaming a type never renames its table.
    static String typeTableName(UUID binaryTypeId) {
        return "register_binary_" + binaryTypeId.toString().replace("-", "_");
    }

    @Override
    public void ensureTableFor(UUID binaryTypeId) {
        String table = typeTableName(binaryTypeId);
        jdbcClient.sql("""
                CREATE TABLE IF NOT EXISTS %s (
                    register_binary_id UUID PRIMARY KEY REFERENCES register_binary(id) ON DELETE CASCADE,
                    properties         JSONB NOT NULL
                )
                """.formatted(table)).update();
        jdbcClient.sql("CREATE INDEX IF NOT EXISTS rb_%s_properties ON %s USING GIN (properties)"
                .formatted(binaryTypeId.toString().replace("-", "_"), table)).update();
    }
}
