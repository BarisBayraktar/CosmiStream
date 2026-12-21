/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.nio.file.Path;
import java.util.Map;

/** Runtime configuration, read from environment variables. */
public final class Config {
    public final String token;
    public final String bind;
    public final int port;
    public final Path dataDir;
    public final long intervalMinutes;
    public final long initialDelaySeconds;
    public final String vapidSubject;
    public final boolean allowPrivateEndpoints;
    public final int maxDevices;
    public final int maxFollowsPerDevice;
    public final String cinemetaBaseUrl;
    public final long upcomingHours;
    public final boolean debug;

    public Config(String token, String bind, int port, Path dataDir, long intervalMinutes, long initialDelaySeconds,
                  String vapidSubject, boolean allowPrivateEndpoints, int maxDevices, int maxFollowsPerDevice,
                  String cinemetaBaseUrl, long upcomingHours, boolean debug) {
        this.token = token;
        this.bind = bind;
        this.port = port;
        this.dataDir = dataDir;
        this.intervalMinutes = intervalMinutes;
        this.initialDelaySeconds = initialDelaySeconds;
        this.vapidSubject = vapidSubject;
        this.allowPrivateEndpoints = allowPrivateEndpoints;
        this.maxDevices = maxDevices;
        this.maxFollowsPerDevice = maxFollowsPerDevice;
        this.cinemetaBaseUrl = cinemetaBaseUrl.endsWith("/")
                ? cinemetaBaseUrl.substring(0, cinemetaBaseUrl.length() - 1) : cinemetaBaseUrl;
        this.upcomingHours = upcomingHours;
        this.debug = debug;
    }

    public static Config fromEnv(Map<String, String> env) {
        String token = env.getOrDefault("NOTIFIER_TOKEN", "").trim();
        if (token.length() < 16) {
            throw new IllegalArgumentException("NOTIFIER_TOKEN must be set to a secret of at least 16 characters");
        }
        String subject = env.getOrDefault("NOTIFIER_VAPID_SUBJECT", "mailto:admin@localhost").trim();
        if (!subject.startsWith("mailto:") && !subject.startsWith("https://")) {
            throw new IllegalArgumentException("NOTIFIER_VAPID_SUBJECT must be a mailto: or https: URI");
        }
        return new Config(
                token,
                env.getOrDefault("NOTIFIER_BIND", "0.0.0.0"),
                intEnv(env, "NOTIFIER_PORT", 8080, 1, 65535),
                Path.of(env.getOrDefault("NOTIFIER_DATA_DIR", "./data")),
                intEnv(env, "NOTIFIER_INTERVAL_MINUTES", 180, 5, 7 * 24 * 60),
                intEnv(env, "NOTIFIER_INITIAL_DELAY_SECONDS", 60, 0, 86400),
                subject,
                Boolean.parseBoolean(env.getOrDefault("NOTIFIER_ALLOW_PRIVATE_ENDPOINTS", "false").trim()),
                intEnv(env, "NOTIFIER_MAX_DEVICES", 50, 1, 100_000),
                2000,
                env.getOrDefault("NOTIFIER_CINEMETA_URL", "https://v3-cinemeta.strem.io"),
                intEnv(env, "NOTIFIER_UPCOMING_HOURS", 24, 1, 24 * 14),
                "debug".equalsIgnoreCase(env.getOrDefault("NOTIFIER_LOG_LEVEL", "info").trim()));
    }

    private static int intEnv(Map<String, String> env, String name, int def, int min, int max) {
        String v = env.get(name);
        if (v == null || v.isBlank()) return def;
        try {
            int n = Integer.parseInt(v.trim());
            if (n < min || n > max) throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
            return n;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
    }
}
