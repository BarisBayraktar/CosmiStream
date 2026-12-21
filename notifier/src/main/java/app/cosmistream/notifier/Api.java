/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The /v1 HTTP API (JDK HttpServer). */
public final class Api {
    public static final int MAX_BODY = 64 * 1024;
    private static final int DRAIN_LIMIT = 1024 * 1024;
    private static final Pattern DEVICE_PATH = Pattern.compile("/v1/devices/([A-Za-z0-9_-]{8,64})(/test)?/?");
    private static final Pattern FOLLOW_ID = Pattern.compile("[A-Za-z0-9:._-]{1,64}");
    private static final Pattern LANG = Pattern.compile("[A-Za-z]{2,3}([_-][A-Za-z0-9]{1,8}){0,3}");

    /** An error with an HTTP status and a client-safe message. */
    static final class ApiError extends Exception {
        private static final long serialVersionUID = 1L;
        final int status;
        final Map<String, Object> extra = new LinkedHashMap<>();

        ApiError(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private final Config config;
    private final Store store;
    private final PushSender sender;
    private final byte[] tokenHash;
    private HttpServer server;
    private ExecutorService executor;

    public Api(Config config, Store store, PushSender sender) {
        this.config = config;
        this.store = store;
        this.sender = sender;
        this.tokenHash = sha256(config.token);
    }

    public synchronized int start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(config.bind, config.port), 64);
        executor = Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "notifier-http");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
        return server.getAddress().getPort();
    }

    public synchronized void stop() {
        if (server != null) server.stop(0);
        if (executor != null) executor.shutdownNow();
    }

    private void handle(HttpExchange ex) throws IOException {
        int status;
        Map<String, Object> body;
        try {
            body = route(ex);
            status = 200;
        } catch (ApiError e) {
            status = e.status;
            body = new LinkedHashMap<>();
            body.put("ok", false);
            body.put("error", e.getMessage());
            body.putAll(e.extra);
        } catch (Exception e) {
            Log.warn("internal error on " + ex.getRequestMethod() + " " + ex.getRequestURI().getPath() + ": " + e);
            status = 500;
            body = new LinkedHashMap<>();
            body.put("ok", false);
            body.put("error", "internal error");
        }
        byte[] out = Json.write(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(status, out.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(out);
        } finally {
            ex.close();
        }
    }

    private Map<String, Object> route(HttpExchange ex) throws Exception {
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod().toUpperCase();
        if (path.equals("/v1/health") || path.equals("/v1/health/")) {
            requireMethod(ex, method, "GET");
            Map<String, Object> m = ok();
            m.put("version", Main.version());
            return m;
        }
        if (!path.startsWith("/v1/")) throw new ApiError(404, "not found");
        authenticate(ex);
        if (path.equals("/v1/vapid") || path.equals("/v1/vapid/")) {
            requireMethod(ex, method, "GET");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("publicKey", sender.vapidPublicKey());
            return m;
        }
        if (path.startsWith("/v1/devices/")) {
            Matcher dm = DEVICE_PATH.matcher(path);
            if (!dm.matches()) throw new ApiError(400, "deviceId must be 8-64 characters of [A-Za-z0-9_-]");
            String deviceId = dm.group(1);
            if (dm.group(2) != null) {
                requireMethod(ex, method, "POST");
                drainBody(ex);
                return test(deviceId);
            }
            if (method.equals("PUT")) return upsert(deviceId, readBody(ex));
            if (method.equals("DELETE")) {
                drainBody(ex);
                store.delete(deviceId);
                Log.info("device " + Log.dev(deviceId) + " unregistered");
                return ok();
            }
            ex.getResponseHeaders().set("Allow", "PUT, DELETE");
            throw new ApiError(405, "method not allowed");
        }
        throw new ApiError(404, "not found");
    }

    // ---------------------------------------------------------------- handlers

    private Map<String, Object> upsert(String deviceId, String json) throws Exception {
        Map<String, Object> req;
        try {
            req = Json.parseObject(json);
        } catch (IllegalArgumentException e) {
            throw new ApiError(400, "body must be a JSON object");
        }
        String endpoint = Json.str(req, "endpoint");
        try {
            EndpointGuard.validate(endpoint, config.allowPrivateEndpoints);
        } catch (IllegalArgumentException e) {
            throw new ApiError(400, e.getMessage());
        }
        String p256dh = Json.str(req, "p256dh");
        String auth = Json.str(req, "auth");
        try {
            WebPushCrypto.publicKeyFromRaw(WebPushCrypto.b64urlDecode(p256dh));
        } catch (RuntimeException e) {
            throw new ApiError(400, "p256dh must be a base64url-encoded uncompressed P-256 public key");
        }
        try {
            if (WebPushCrypto.b64urlDecode(auth).length != 16) throw new IllegalArgumentException();
        } catch (RuntimeException e) {
            throw new ApiError(400, "auth must be a base64url-encoded 16-byte secret");
        }
        String lang = Json.str(req, "lang");
        if (lang == null || lang.isBlank()) lang = "en";
        else if (!LANG.matcher(lang).matches()) throw new ApiError(400, "lang must be a language tag such as \"en\"");

        Object followsRaw = req.get("follows");
        if (followsRaw != null && !(followsRaw instanceof List)) throw new ApiError(400, "follows must be an array");
        List<?> rawList = followsRaw == null ? List.of() : (List<?>) followsRaw;
        if (rawList.size() > config.maxFollowsPerDevice) {
            throw new ApiError(400, "too many follows (max " + config.maxFollowsPerDevice + ")");
        }
        Map<String, Store.Follow> follows = new LinkedHashMap<>();
        for (Object o : rawList) {
            if (!(o instanceof Map)) throw new ApiError(400, "each follow must be an object");
            @SuppressWarnings("unchecked") Map<String, Object> f = (Map<String, Object>) o;
            String id = Json.str(f, "id");
            String type = Json.str(f, "type");
            if (id == null || !FOLLOW_ID.matcher(id).matches()) throw new ApiError(400, "follow id is invalid");
            if (!"series".equals(type) && !"movie".equals(type)) {
                throw new ApiError(400, "follow type must be \"series\" or \"movie\"");
            }
            String title = Json.str(f, "title");
            if (title != null) {
                title = title.strip();
                if (title.length() > 300) title = title.substring(0, 300);
                if (title.isEmpty()) title = null;
            }
            Store.Follow follow = new Store.Follow(id, type, title, 0);
            follows.put(follow.key(), follow);
        }

        boolean isNew = !store.exists(deviceId);
        if (isNew && store.deviceCount() >= config.maxDevices) {
            throw new ApiError(403, "device limit reached (NOTIFIER_MAX_DEVICES=" + config.maxDevices + ")");
        }
        int n = store.upsert(deviceId, endpoint, p256dh, auth, lang, follows.values(), System.currentTimeMillis());
        Log.info("device " + Log.dev(deviceId) + (isNew ? " registered" : " updated") + " via "
                + Log.endpointHost(endpoint) + " with " + n + " follows");
        Map<String, Object> m = ok();
        m.put("follows", n);
        return m;
    }

    private Map<String, Object> test(String deviceId) throws Exception {
        Store.Device d = store.get(deviceId);
        if (d == null) throw new ApiError(404, "device not registered");
        PushSender.Result r = sender.send(d.endpoint, d.p256dh, d.auth, Payloads.test());
        if (r.ok()) {
            Log.info("test push delivered to device " + Log.dev(deviceId));
            return ok();
        }
        ApiError err;
        if (r.status > 0) {
            boolean gone = r.gone();
            if (gone) store.deleteIfEndpoint(d.id, d.endpoint);
            err = new ApiError(502, "push endpoint returned HTTP " + r.status
                    + (gone ? " (subscription gone; device removed)" : ""));
            err.extra.put("status", r.status);
        } else {
            err = new ApiError(502, "push delivery failed: " + r.error);
        }
        Log.warn("test push to device " + Log.dev(deviceId) + " via " + Log.endpointHost(d.endpoint) + " failed: " + r);
        throw err;
    }

    // ---------------------------------------------------------------- helpers

    private void authenticate(HttpExchange ex) throws ApiError {
        String h = ex.getRequestHeaders().getFirst("Authorization");
        String given = "";
        if (h != null && h.length() > 7 && h.regionMatches(true, 0, "Bearer ", 0, 7)) given = h.substring(7).trim();
        // Compare fixed-length digests in constant time (no early exit, no length leak).
        if (!MessageDigest.isEqual(sha256(given), tokenHash) || given.isEmpty()) {
            ex.getResponseHeaders().set("WWW-Authenticate", "Bearer");
            throw new ApiError(401, "unauthorized");
        }
    }

    private static void requireMethod(HttpExchange ex, String method, String expected) throws ApiError {
        if (!method.equals(expected)) {
            ex.getResponseHeaders().set("Allow", expected);
            throw new ApiError(405, "method not allowed");
        }
    }

    private static String readBody(HttpExchange ex) throws IOException, ApiError {
        String cl = ex.getRequestHeaders().getFirst("Content-Length");
        if (cl != null) {
            try {
                // Grossly oversized: refuse without reading (the connection is closed afterwards).
                if (Long.parseLong(cl.trim()) > DRAIN_LIMIT) throw new ApiError(413, "request body too large (max 64 KB)");
            } catch (NumberFormatException e) {
                throw new ApiError(400, "bad Content-Length");
            }
        }
        byte[] data;
        try (InputStream in = ex.getRequestBody()) {
            data = in.readNBytes(MAX_BODY + 1);
            if (data.length > MAX_BODY) {
                // Discard a moderately oversized body so the client can read the 413 response.
                long skipped = 0;
                byte[] sink = new byte[8192];
                int n;
                while (skipped < DRAIN_LIMIT && (n = in.read(sink)) > 0) skipped += n;
                throw new ApiError(413, "request body too large (max 64 KB)");
            }
        }
        return new String(data, StandardCharsets.UTF_8);
    }

    private static void drainBody(HttpExchange ex) throws IOException, ApiError {
        readBody(ex);
    }

    private static Map<String, Object> ok() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        return m;
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
