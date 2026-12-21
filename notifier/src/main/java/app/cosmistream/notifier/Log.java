/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Concise stdout/stderr logging. Never pass full push endpoints, tokens or keys here. */
public final class Log {
    static volatile boolean debug;

    private Log() {}

    public static void info(String msg) {
        System.out.println(Instant.now().truncatedTo(ChronoUnit.SECONDS) + " INFO  " + msg);
    }

    public static void warn(String msg) {
        System.out.println(Instant.now().truncatedTo(ChronoUnit.SECONDS) + " WARN  " + msg);
    }

    public static void debug(String msg) {
        if (debug) System.out.println(Instant.now().truncatedTo(ChronoUnit.SECONDS) + " DEBUG " + msg);
    }

    /** Redacts a push endpoint to its host, e.g. "ntfy.sh/…". */
    public static String endpointHost(String endpoint) {
        try {
            String host = URI.create(endpoint).getHost();
            return (host == null ? "?" : host) + "/…";
        } catch (RuntimeException e) {
            return "?";
        }
    }

    /** Shortens a device id for logs. */
    public static String dev(String deviceId) {
        return deviceId.length() <= 6 ? deviceId : deviceId.substring(0, 6) + "…";
    }
}
