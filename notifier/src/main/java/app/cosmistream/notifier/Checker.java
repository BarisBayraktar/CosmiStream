/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/** One notification cycle: fetch Cinemeta once per followed id, then push what is new per device. */
public final class Checker {
    private static final Pattern IMDB_ID = Pattern.compile("tt\\d{1,12}");

    /** Counters for one cycle (also used by tests). */
    public static final class Stats {
        public int devices;
        public int fetched;
        public int fetchErrors;
        public int sent;
        public int failed;
        public int removed;

        @Override
        public String toString() {
            return "devices=" + devices + " fetched=" + fetched + " fetchErrors=" + fetchErrors
                    + " sent=" + sent + " failed=" + failed + " removedDevices=" + removed;
        }
    }

    private static final class Pending {
        final byte[] payload;
        final List<String> keys;
        final String label;

        Pending(byte[] payload, List<String> keys, String label) {
            this.payload = payload;
            this.keys = keys;
            this.label = label;
        }
    }

    private final Store store;
    private final PushSender sender;
    private final Cinemeta cinemeta;
    private final LongSupplier clock;
    private final long upcomingWindowMillis;

    public Checker(Store store, PushSender sender, Cinemeta cinemeta, LongSupplier clock, long upcomingHours) {
        this.store = store;
        this.sender = sender;
        this.cinemeta = cinemeta;
        this.clock = clock;
        this.upcomingWindowMillis = upcomingHours * 3600_000L;
    }

    public synchronized Stats runCycle() {
        Stats stats = new Stats();
        List<Store.Device> devices = store.snapshot();
        stats.devices = devices.size();
        Map<String, Cinemeta.Meta> cache = new HashMap<>();
        Map<String, Boolean> attempted = new HashMap<>();
        for (Store.Device d : devices) {
            for (Store.Follow f : d.follows.values()) {
                if (attempted.containsKey(f.key())) continue;
                attempted.put(f.key(), Boolean.TRUE);
                if (!IMDB_ID.matcher(f.id).matches()) {
                    Log.debug("skipping non-IMDb id " + f.key());
                    continue;
                }
                try {
                    Cinemeta.Meta meta = cinemeta.fetch(f.type, f.id);
                    stats.fetched++;
                    if (meta != null) {
                        cache.put(f.key(), meta);
                        Log.debug("meta " + f.key() + ": " + describe(meta));
                    } else {
                        Log.debug("meta " + f.key() + ": not found");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return stats;
                } catch (Exception e) {
                    stats.fetchErrors++;
                    Log.warn("Cinemeta fetch failed for " + f.key() + ": " + e.getMessage());
                }
            }
        }

        long now = clock.getAsLong();
        for (Store.Device d : devices) {
            List<Pending> pending = new ArrayList<>();
            for (Store.Follow f : d.follows.values()) {
                Cinemeta.Meta meta = cache.get(f.key());
                if (meta == null) continue;
                Pending p = "series".equals(f.type) ? seriesUpdate(d, f, meta, now) : movieUpdate(d, f, meta, now);
                if (p != null) pending.add(p);
            }
            for (Pending p : pending) {
                PushSender.Result r;
                try {
                    r = sender.send(d.endpoint, d.p256dh, d.auth, p.payload);
                } catch (RuntimeException e) {
                    r = new PushSender.Result(-1, "delivery error"); // one device must never stop the others
                }
                if (r.ok()) {
                    stats.sent++;
                    try {
                        store.markSent(d.id, p.keys);
                    } catch (Exception e) {
                        Log.warn("could not persist state: " + e.getMessage());
                    }
                    Log.info("pushed " + p.label + " to device " + Log.dev(d.id));
                } else if (r.gone()) {
                    stats.removed++;
                    try {
                        store.deleteIfEndpoint(d.id, d.endpoint);
                    } catch (Exception e) {
                        Log.warn("could not persist state: " + e.getMessage());
                    }
                    Log.info("device " + Log.dev(d.id) + " unsubscribed (" + r + " from " + Log.endpointHost(d.endpoint) + "), removed");
                    break;
                } else {
                    // 413/429/5xx/network: keep state, retry next cycle; stop for this device now.
                    stats.failed++;
                    Log.warn("push to device " + Log.dev(d.id) + " via " + Log.endpointHost(d.endpoint) + " failed: " + r
                            + "; will retry next cycle");
                    break;
                }
            }
        }
        return stats;
    }

    private Pending seriesUpdate(Store.Device d, Store.Follow f, Cinemeta.Meta meta, long now) {
        Map<String, Cinemeta.Episode> fresh = new LinkedHashMap<>();
        for (Cinemeta.Episode e : meta.episodes) {
            if (e.season <= 0 || e.released > now || e.released <= f.since) continue;
            String key = f.id + ":" + e.season + ":" + e.episode;
            if (d.sent.contains(key)) continue;
            fresh.putIfAbsent(key, e);
        }
        if (fresh.isEmpty()) return null;
        Cinemeta.Episode latest = null;
        for (Cinemeta.Episode e : fresh.values()) {
            if (latest == null || e.released > latest.released
                    || (e.released == latest.released && (e.season > latest.season
                    || (e.season == latest.season && e.episode > latest.episode)))) {
                latest = e;
            }
        }
        String title = meta.name != null && !meta.name.isBlank() ? meta.name : f.title;
        return new Pending(Payloads.episode(f.id, title, latest, fresh.size(), meta.poster),
                new ArrayList<>(fresh.keySet()),
                "episode " + f.id + " S" + latest.season + "E" + latest.episode + (fresh.size() > 1 ? " (+" + (fresh.size() - 1) + ")" : ""));
    }

    private Pending movieUpdate(Store.Device d, Store.Follow f, Cinemeta.Meta meta, long now) {
        if (meta.released == null) return null;
        long released = meta.released;
        if (released <= f.since) return null; // already out when followed
        String title = meta.name != null && !meta.name.isBlank() ? meta.name : f.title;
        String movieKey = f.id + ":movie";
        String upcomingKey = f.id + ":upcoming:" + Instant.ofEpochMilli(released).atZone(ZoneOffset.UTC).toLocalDate();
        if (released <= now) {
            if (d.sent.contains(movieKey)) return null;
            return new Pending(Payloads.movie("movie", f.id, title, released, meta.poster),
                    List.of(movieKey, upcomingKey), "movie " + f.id);
        }
        if (released - upcomingWindowMillis <= now && !d.sent.contains(upcomingKey)) {
            return new Pending(Payloads.movie("upcoming", f.id, title, released, meta.poster),
                    List.of(upcomingKey), "upcoming " + f.id);
        }
        return null;
    }

    private static String describe(Cinemeta.Meta m) {
        if (m.episodes.isEmpty()) {
            return "\"" + m.name + "\" released=" + (m.released == null ? "?" : Payloads.iso(m.released));
        }
        Cinemeta.Episode last = null;
        for (Cinemeta.Episode e : m.episodes) if (last == null || e.released > last.released) last = e;
        return "\"" + m.name + "\" episodes=" + m.episodes.size() + " last=S" + last.season + "E" + last.episode
                + " " + Payloads.iso(last.released);
    }
}
