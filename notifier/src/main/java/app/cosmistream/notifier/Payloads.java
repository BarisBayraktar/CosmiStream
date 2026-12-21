/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/** Builds the decrypted notification payload JSON (kept at or below {@link #MAX_BYTES}). */
public final class Payloads {
    public static final int MAX_BYTES = 3072;
    private static final DateTimeFormatter ISO_MILLIS =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private Payloads() {}

    public static String iso(long epochMillis) {
        return ISO_MILLIS.format(Instant.ofEpochMilli(epochMillis));
    }

    public static byte[] episode(String id, String title, Cinemeta.Episode latest, int count, String poster) {
        Map<String, Object> m = base("episode", id, "series", title);
        m.put("season", latest.season);
        m.put("episode", latest.episode);
        if (latest.title != null && !latest.title.isBlank()) m.put("episodeTitle", latest.title);
        if (count > 1) m.put("count", count);
        m.put("released", iso(latest.released));
        if (poster != null) m.put("poster", poster);
        m.put("deepLink", "cosmistream://details/series/" + enc(id) + "?season=" + latest.season + "&episode=" + latest.episode);
        return finish(m);
    }

    /** kind is "movie" (released) or "upcoming" (about to be released). */
    public static byte[] movie(String kind, String id, String title, long released, String poster) {
        Map<String, Object> m = base(kind, id, "movie", title);
        m.put("released", iso(released));
        if (poster != null) m.put("poster", poster);
        m.put("deepLink", "cosmistream://details/movie/" + enc(id));
        return finish(m);
    }

    public static byte[] test() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("v", 1);
        m.put("kind", "test");
        m.put("title", "CosmiStream notifier");
        m.put("sentAt", iso(System.currentTimeMillis()));
        return finish(m);
    }

    private static Map<String, Object> base(String kind, String id, String type, String title) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("v", 1);
        m.put("kind", kind);
        m.put("id", id);
        m.put("type", type);
        m.put("title", title == null ? id : title);
        return m;
    }

    private static byte[] finish(Map<String, Object> m) {
        byte[] out = Json.write(m).getBytes(StandardCharsets.UTF_8);
        if (out.length <= MAX_BYTES) return out;
        m.remove("poster");
        truncate(m, "title", 120);
        truncate(m, "episodeTitle", 120);
        out = Json.write(m).getBytes(StandardCharsets.UTF_8);
        if (out.length <= MAX_BYTES) return out;
        m.remove("episodeTitle");
        truncate(m, "title", 40);
        return Json.write(m).getBytes(StandardCharsets.UTF_8);
    }

    private static void truncate(Map<String, Object> m, String key, int max) {
        Object v = m.get(key);
        if (v instanceof String && ((String) v).length() > max) m.put(key, ((String) v).substring(0, max - 1) + "…");
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
