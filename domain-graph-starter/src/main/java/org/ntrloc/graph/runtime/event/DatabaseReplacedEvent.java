/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.event;

/**
 * The database was replaced underneath the running application -- restored from a backup, say, or (in the
 * tests) reset to a known starting point before each test class. Whatever this node keeps in memory from it
 * (the schema, grants, users' access, sign-in providers, Flowable's definitions) may now describe a database
 * that no longer exists, so each cache drops or rebuilds what it holds. Published locally; whoever replaces
 * the database publishes it on each node.
 */
@SuppressWarnings("java:S2094")
public record DatabaseReplacedEvent() {
}
