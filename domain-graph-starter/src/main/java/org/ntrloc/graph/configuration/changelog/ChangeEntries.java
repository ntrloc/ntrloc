/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changelog;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipalHolder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * An append-only log of configuration changes, in one table: live's (ChangeLog), or drafts' (DraftChangeLog, each entry
 * scoped to its draft). Appending joins the caller's transaction, so an entry commits or rolls back with the change it
 * records. Who made it comes from the request's principal; {@link #withSource} names where it came from, and with no
 * principal (work outside a request) the change is the system's.
 */
public abstract class ChangeEntries {

    /**
     * One change: {@code before}/{@code after} describe it (names included), {@code refs} every id it touches.
     *
     * @param seq its position
     * @param at when it was made
     * @param actorId who made it; null for the system
     * @param actorName their name then
     * @param source where it came from, e.g. "startup" or a draft
     * @param kind what kind of change
     * @param elementKey the element it's about
     * @param refs every id it touches
     * @param before the element before
     * @param after the element after
     */
    public record Entry(long seq, OffsetDateTime at, UUID actorId, String actorName, String source, String kind,
                        String elementKey, List<UUID> refs, Map<String, Object> before, Map<String, Object> after) {}

    private static final ThreadLocal<String> SOURCE = new ThreadLocal<>();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final JdbcClient jdbcClient;
    private final String table;
    /** The column an entry's scope goes in (draft_id), or null for an unscoped log (live's). */
    private final String scopeColumn;

    /**
     * Creates a log over one table.
     *
     * @param jdbcClient runs the SQL
     * @param table the table
     * @param scopeColumn the column scoping entries (a draft's), or null for none
     */
    protected ChangeEntries(JdbcClient jdbcClient, String table, String scopeColumn) {
        this.jdbcClient = jdbcClient;
        this.table = table;
        this.scopeColumn = scopeColumn;
    }

    /**
     * Runs {@code work} with its changes recorded as coming from {@code source}: e.g. "startup" (no principal, so the
     * system's), or "draft 'Q4 access'" (an admin applying a draft).
     *
     * @param source where the changes come from
     * @param work what to run
     */
    public static void withSource(String source, Runnable work) {
        String previous = SOURCE.get();
        SOURCE.set(source);
        try {
            work.run();
        } finally {
            if (previous == null) SOURCE.remove();
            else SOURCE.set(previous);
        }
    }

    /**
     * As withSource, for work with a result.
     *
     * @param <T> the result's type
     * @param source where the changes come from
     * @param work what to run
     * @return its result
     */
    public static <T> T withSource(String source, Supplier<T> work) {
        String previous = SOURCE.get();
        SOURCE.set(source);
        try {
            return work.get();
        } finally {
            if (previous == null) SOURCE.remove();
            else SOURCE.set(previous);
        }
    }

    /**
     * Appends an entry, by the current actor.
     *
     * @param scope the scope, or null
     * @param kind what kind of change
     * @param elementKey the element it's about
     * @param refs every id it touches
     * @param before the element before
     * @param after the element after
     */
    protected void append(UUID scope, String kind, String elementKey, Collection<UUID> refs, Map<String, ?> before, Map<String, ?> after) {
        append(scope, null, kind, elementKey, refs, before, after);
    }

    /**
     * schemaRevision: the schema revision a schema change belongs to (live's log only; null for anything else).
     *
     * @param scope the scope, or null
     * @param schemaRevision the schema revision, or null
     * @param kind what kind of change
     * @param elementKey the element it's about
     * @param refs every id it touches
     * @param before the element before
     * @param after the element after
     */
    protected void append(UUID scope, Long schemaRevision, String kind, String elementKey, Collection<UUID> refs, Map<String, ?> before,
                          Map<String, ?> after) {
        NtrlocPrincipal actor = currentActor();
        String source = SOURCE.get();
        String scoped = scopeColumn == null ? "" : scopeColumn + ", ";
        String revisionColumn = schemaRevision == null ? "" : ", schema_revision";
        String revisionValue = schemaRevision == null ? "" : ", :schemaRevision";
        jdbcClient.sql("INSERT INTO " + table + " (" + scoped + "actor_id, actor_name, source, kind, element_key, refs, before, after"
                        + revisionColumn + ") VALUES (" + (scopeColumn == null ? "" : ":scope, ") + ":actorId, :actorName, :source, :kind, :elementKey,"
                        + " CAST(:refs AS uuid[]), CAST(:before AS jsonb), CAST(:after AS jsonb)" + revisionValue + ")")
                .param("scope", scope)
                .param("schemaRevision", schemaRevision)
                .param("actorId", actor == null ? null : actor.id())
                .param("actorName", actor == null ? null : actor.displayName())
                .param("source", actor == null && source == null ? "system" : source)
                .param("kind", kind)
                .param("elementKey", elementKey)
                .param("refs", refs.stream().filter(Objects::nonNull).distinct().map(UUID::toString).collect(Collectors.joining(",", "{", "}")))
                .param("before", before == null ? null : JSON.writeValueAsString(before))
                .param("after", after == null ? null : JSON.writeValueAsString(after))
                .update();
    }

    /**
     * Every entry in the scope (a draft's), oldest first.
     *
     * @param scope the scope
     * @return the entries
     */
    protected List<Entry> entriesIn(UUID scope) {
        return entries(" WHERE " + scopeColumn + " = :value", scope);
    }

    /**
     * The latest entry's position; 0 when there are none.
     *
     * @return the position
     */
    public long latestPosition() {
        return jdbcClient.sql("SELECT COALESCE(MAX(seq), 0) FROM " + table).query(Long.class).single();
    }

    /**
     * Every entry after {@code position}, oldest first.
     *
     * @param position the position
     * @return the entries
     */
    public List<Entry> entriesAfter(long position) {
        return entries(" WHERE seq > :value", position);
    }

    /**
     * The position of the latest entry for one element; 0 when there are none.
     *
     * @param elementKey the element
     * @return the position
     */
    public long latestPositionFor(String elementKey) {
        return jdbcClient.sql("SELECT COALESCE(MAX(seq), 0) FROM " + table + " WHERE element_key = :key").param("key", elementKey)
                .query(Long.class).single();
    }

    /**
     * One element's entries after {@code position}, oldest first.
     *
     * @param elementKey the element
     * @param position the position
     * @return the entries
     */
    public List<Entry> entriesFor(String elementKey, long position) {
        return jdbcClient.sql("SELECT " + ENTRY_COLUMNS + " FROM " + table + " l WHERE l.element_key = :key AND l.seq > :position ORDER BY l.seq")
                .param("key", elementKey).param("position", position)
                .query((rs, _) -> entry(rs))
                .list();
    }

    /** The columns an Entry is read from, for queries over a log's table (aliased {@code l}). */
    public static final String ENTRY_COLUMNS = "l.seq, l.at, l.actor_id, l.actor_name, l.source, l.kind, l.element_key,"
            + " l.refs::text AS refs, l.before::text AS before, l.after::text AS after";

    private List<Entry> entries(String where, Object value) {
        return jdbcClient.sql("SELECT " + ENTRY_COLUMNS + " FROM " + table + " l" + where.replace(" WHERE ", " WHERE l.") + " ORDER BY l.seq")
                .param("value", value)
                .query((rs, _) -> entry(rs))
                .list();
    }

    /**
     * One Entry, from a row with ENTRY_COLUMNS.
     *
     * @param rs the result set, at the row
     * @return the entry
     * @throws java.sql.SQLException when the row can't be read
     */
    public static Entry entry(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Entry(rs.getLong("seq"), rs.getObject("at", OffsetDateTime.class),
                rs.getObject("actor_id", UUID.class), rs.getString("actor_name"), rs.getString("source"),
                rs.getString("kind"), rs.getString("element_key"), refs(rs.getString("refs")),
                map(rs.getString("before")), map(rs.getString("after")));
    }

    /**
     * Who is making the current change, or null for the system.
     *
     * @return the actor, or null
     */
    public static NtrlocPrincipal currentActor() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) return null;
        if (auth.getPrincipal() instanceof NtrlocPrincipal principal) return principal;
        if (auth.getPrincipal() instanceof NtrlocPrincipalHolder holder) return holder.ntrlocPrincipal();
        return null;
    }

    private static List<UUID> refs(String array) {
        String inner = array.substring(1, array.length() - 1);
        if (inner.isEmpty()) return List.of();
        return Arrays.stream(inner.split(",")).map(UUID::fromString).collect(Collectors.toCollection(LinkedHashSet::new)).stream().toList();
    }

    private static Map<String, Object> map(String json) {
        return json == null ? null : JSON.readValue(json, MAP);
    }
}
