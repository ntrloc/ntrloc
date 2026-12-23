/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Ports for servers a test starts itself, chosen before they bind: from below the OS's ephemeral range (49152-65535 on
 * macOS and Windows, 32768-60999 on Linux), which it also draws on for the local end of every outgoing connection. A
 * port from there, released until the server binds it, can be taken meanwhile by any connection the suite opens. Each
 * is handed out once per JVM; the start is random, so two builds at once rarely meet.
 */
public final class TestPorts {

    private static final int FIRST = 20_000;
    private static final int COUNT = 10_000;
    private static final Set<Integer> HANDED_OUT = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger NEXT = new AtomicInteger(ThreadLocalRandom.current().nextInt(COUNT));

    private TestPorts() {
    }

    /** A port nothing here listens on now, not handed out before. */
    public static int unused() {
        for (int tries = 0; tries < COUNT; tries++) {
            int port = FIRST + Math.floorMod(NEXT.getAndIncrement(), COUNT);
            if (HANDED_OUT.add(port) && bindable(port)) return port;
        }
        throw new IllegalStateException("No port free between " + FIRST + " and " + (FIRST + COUNT - 1));
    }

    private static boolean bindable(int port) {
        try (ServerSocket socket = new ServerSocket()) {
            socket.setReuseAddress(false);
            socket.bind(new InetSocketAddress(port));
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
