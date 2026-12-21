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
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Duration;

/** Delivers encrypted WebPush messages with VAPID authorization. */
public final class PushSender {
    public static final int TTL_SECONDS = 86400;

    /** Outcome of a delivery attempt; status is -1 for network errors or a rejected endpoint. */
    public static final class Result {
        public final int status;
        public final String error;

        Result(int status, String error) {
            this.status = status;
            this.error = error;
        }

        public boolean ok() {
            return status >= 200 && status < 300;
        }

        /** The subscription no longer exists; the device should be removed. */
        public boolean gone() {
            return status == 404 || status == 410;
        }

        @Override
        public String toString() {
            return status > 0 ? "HTTP " + status : String.valueOf(error);
        }
    }

    private final KeyPair vapid;
    private final String vapidPublicKey;
    private final String subject;
    private final boolean allowPrivate;
    private final HttpClient http;

    public PushSender(KeyPair vapid, String subject, boolean allowPrivate) {
        this.vapid = vapid;
        this.vapidPublicKey = WebPushCrypto.b64url(WebPushCrypto.rawPublicKey((ECPublicKey) vapid.getPublic()));
        this.subject = subject;
        this.allowPrivate = allowPrivate;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER) // a redirect could bypass the SSRF guard
                .build();
    }

    public String vapidPublicKey() {
        return vapidPublicKey;
    }

    public Result send(String endpoint, String p256dh, String auth, byte[] payload) {
        URI uri;
        byte[] body;
        try {
            uri = EndpointGuard.validate(endpoint, allowPrivate); // re-checked at send time (DNS may change)
            body = WebPushCrypto.encrypt(payload, WebPushCrypto.b64urlDecode(p256dh), WebPushCrypto.b64urlDecode(auth));
        } catch (IllegalArgumentException e) {
            return new Result(-1, e.getMessage());
        }
        String jwt = WebPushCrypto.vapidJwt(audience(uri), subject,
                System.currentTimeMillis() / 1000 + 12 * 3600, (ECPrivateKey) vapid.getPrivate());
        HttpRequest.Builder rb = HttpRequest.newBuilder(uri);
        // Cleartext (LAN) endpoints: plain HTTP/1.1, no h2c upgrade attempt. TLS endpoints may negotiate HTTP/2.
        if ("http".equalsIgnoreCase(uri.getScheme())) rb.version(HttpClient.Version.HTTP_1_1);
        HttpRequest req = rb
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/octet-stream")
                .header("Content-Encoding", "aes128gcm")
                .header("TTL", String.valueOf(TTL_SECONDS))
                .header("Urgency", "normal")
                .header("Authorization", "vapid t=" + jwt + ", k=" + vapidPublicKey)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        try {
            HttpResponse<Void> res = http.send(req, HttpResponse.BodyHandlers.discarding());
            return new Result(res.statusCode(), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(-1, "interrupted");
        } catch (Exception e) {
            return new Result(-1, e.getClass().getSimpleName());
        }
    }

    /** VAPID audience: the origin of the push resource. */
    static String audience(URI uri) {
        String scheme = uri.getScheme().toLowerCase();
        int port = uri.getPort();
        boolean defaultPort = port == -1 || (scheme.equals("https") && port == 443) || (scheme.equals("http") && port == 80);
        return scheme + "://" + uri.getHost().toLowerCase() + (defaultPort ? "" : ":" + port);
    }
}
