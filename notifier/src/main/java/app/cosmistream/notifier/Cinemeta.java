/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Throttled client for the Stremio Cinemeta meta endpoint. */
public final class Cinemeta {
    private static final int MAX_BODY = 16 * 1024 * 1024;

    public static final class Episode {
        public final int season;
        public final int episode;
        public final long released;
        public final String title;

        Episode(int season, int episode, long released, String title) {
            this.season = season;
            this.episode = episode;
            this.released = released;
            this.title = title;
        }
    }

    public static final class Meta {
        public String name;
        public String poster;
        /** Movie release (epoch millis) or null. */
        public Long released;
        public final List<Episode> episodes = new ArrayList<>();
    }

    private final String baseUrl;
    private final long minIntervalMillis;
    private final HttpClient http;
    private long lastRequest;
    /** Shortened in tests. */
    Duration deadline = Duration.ofSeconds(60);

    public Cinemeta(String baseUrl, long minIntervalMillis) {
        this.baseUrl = baseUrl;
        this.minIntervalMillis = minIntervalMillis;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL) // Cinemeta answers with 307 redirects
                .build();
    }

    /** Fetches meta for an id; returns null if Cinemeta has no meta for it. */
    public Meta fetch(String type, String id) throws IOException, InterruptedException {
        throttle();
        URI uri = URI.create(baseUrl + "/meta/" + enc(type) + "/" + enc(id) + ".json");
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .header("User-Agent", "CosmiStream-Notifier/" + Main.version())
                .GET().build();
        HttpResponse<byte[]> res = send(req);
        String body = new String(res.body(), StandardCharsets.UTF_8);
        if (res.statusCode() == 404) return null;
        if (res.statusCode() != 200) throw new IOException("Cinemeta returned HTTP " + res.statusCode());
        return parse(body);
    }

    /**
     * The whole exchange under one deadline: {@link HttpRequest#timeout} stops counting at the response headers, and
     * a body that stalls would hold the only thread that checks for new releases.
     */
    private HttpResponse<byte[]> send(HttpRequest req) throws IOException, InterruptedException {
        Capped[] body = new Capped[1];
        CompletableFuture<HttpResponse<byte[]>> f = http.sendAsync(req, info -> body[0] = new Capped());
        try {
            return f.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new HttpTimeoutException("Cinemeta took too long to answer");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException) throw (IOException) e.getCause();
            throw new IOException("Cinemeta request failed: " + e.getCause(), e.getCause());
        } finally {
            if (!f.isDone() || f.isCompletedExceptionally()) {
                f.cancel(true);
                if (body[0] != null) body[0].cancel(); // closes the connection even once the headers are in
            }
        }
    }

    /** Collects a body, failing once it passes {@link #MAX_BODY}. */
    private static final class Capped implements HttpResponse.BodySubscriber<byte[]> {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private volatile Flow.Subscription subscription;

        void cancel() {
            Flow.Subscription s = subscription;
            if (s != null) s.cancel();
        }

        @Override public CompletionStage<byte[]> getBody() {
            return result;
        }

        @Override public void onSubscribe(Flow.Subscription s) {
            subscription = s;
            s.request(Long.MAX_VALUE);
        }

        @Override public void onNext(List<ByteBuffer> items) {
            for (ByteBuffer b : items) {
                if (result.isDone()) return;
                if (out.size() + (long) b.remaining() > MAX_BODY) {
                    cancel();
                    result.completeExceptionally(new IOException("Cinemeta response too large"));
                    return;
                }
                byte[] chunk = new byte[b.remaining()];
                b.get(chunk);
                out.write(chunk, 0, chunk.length);
            }
        }

        @Override public void onError(Throwable t) {
            result.completeExceptionally(t);
        }

        @Override public void onComplete() {
            result.complete(out.toByteArray());
        }
    }

    static Meta parse(String body) {
        Map<String, Object> meta = Json.obj(Json.parseObject(body), "meta");
        if (meta == null) return null;
        Meta m = new Meta();
        m.name = Json.str(meta, "name");
        m.poster = Json.str(meta, "poster");
        m.released = parseDate(Json.str(meta, "released"));
        List<Object> videos = Json.arr(meta, "videos");
        if (videos != null) {
            for (Object o : videos) {
                if (!(o instanceof Map)) continue;
                @SuppressWarnings("unchecked") Map<String, Object> v = (Map<String, Object>) o;
                Long season = Json.num(v, "season");
                Long episode = Json.num(v, "episode");
                if (episode == null) episode = Json.num(v, "number");
                Long released = parseDate(Json.str(v, "released"));
                if (released == null) released = parseDate(Json.str(v, "firstAired"));
                if (season == null || episode == null || released == null) continue;
                String title = Json.str(v, "name");
                if (title == null || title.isBlank()) title = Json.str(v, "title");
                m.episodes.add(new Episode(season.intValue(), episode.intValue(), released, title));
            }
        }
        return m;
    }

    static Long parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Instant.parse(s.trim()).toEpochMilli();
        } catch (RuntimeException e) {
            try {
                return LocalDate.parse(s.trim().substring(0, Math.min(10, s.trim().length())))
                        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
            } catch (RuntimeException e2) {
                return null;
            }
        }
    }

    private synchronized void throttle() throws InterruptedException {
        long wait = lastRequest + minIntervalMillis - System.currentTimeMillis();
        if (wait > 0) Thread.sleep(wait);
        lastRequest = System.currentTimeMillis();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
