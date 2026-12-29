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
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.Set;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Delivers encrypted WebPush messages with VAPID authorization.
 *
 * <p>DNS-rebinding safe: the endpoint host is resolved exactly once by {@link EndpointGuard#target}, every
 * address is validated, and the TCP connection is opened to one of those validated addresses. TLS still uses
 * the original host name for SNI and certificate verification (HTTPS endpoint identification), and the
 * {@code Host} header carries the original authority. The request is a minimal HTTP/1.1 POST with
 * {@code Connection: close}; redirects are never followed.
 */
public final class PushSender {
    public static final int TTL_SECONDS = 86400;
    static final int CONNECT_TIMEOUT_MS = 15_000;
    static final int READ_TIMEOUT_MS = 30_000;
    /** At most this many validated addresses are tried (e.g. IPv6 then IPv4). */
    static final int MAX_ADDRESSES = 3;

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
    private final Set<Integer> allowedPorts;
    private final SSLSocketFactory tls = (SSLSocketFactory) SSLSocketFactory.getDefault();

    public PushSender(KeyPair vapid, String subject, boolean allowPrivate) {
        this(vapid, subject, allowPrivate, EndpointGuard.DEFAULT_PORTS);
    }

    public PushSender(KeyPair vapid, String subject, boolean allowPrivate, Set<Integer> allowedPorts) {
        this.vapid = vapid;
        this.vapidPublicKey = WebPushCrypto.b64url(WebPushCrypto.rawPublicKey((ECPublicKey) vapid.getPublic()));
        this.subject = subject;
        this.allowPrivate = allowPrivate;
        this.allowedPorts = Set.copyOf(allowedPorts);
    }

    public String vapidPublicKey() {
        return vapidPublicKey;
    }

    public Result send(String endpoint, String p256dh, String auth, byte[] payload) {
        EndpointGuard.Target target;
        byte[] body;
        try {
            // Re-checked at send time (DNS may change); the addresses returned here are the only ones used.
            target = EndpointGuard.target(endpoint, allowPrivate, allowedPorts);
            body = WebPushCrypto.encrypt(payload, WebPushCrypto.b64urlDecode(p256dh), WebPushCrypto.b64urlDecode(auth));
        } catch (IllegalArgumentException e) {
            return new Result(-1, e.getMessage());
        }
        String jwt = WebPushCrypto.vapidJwt(audience(target.uri), subject,
                System.currentTimeMillis() / 1000 + 12 * 3600, (ECPrivateKey) vapid.getPrivate());
        try {
            byte[] head = requestHead(target, "vapid t=" + jwt + ", k=" + vapidPublicKey, body.length);
            return new Result(post(target, head, body), null);
        } catch (IOException e) {
            return new Result(-1, e.getClass().getSimpleName());
        } catch (RuntimeException e) {
            return new Result(-1, "delivery error");
        }
    }

    /** The longest one delivery may take, TLS included. */
    static long deadlineMs = 30_000;
    private static final ScheduledExecutorService DEADLINES = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "push-deadline");
        t.setDaemon(true);
        return t;
    });

    static byte[] requestHead(EndpointGuard.Target t, String authorization, int contentLength) {
        URI uri = t.uri;
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
        String hostHeader = t.host.indexOf(':') >= 0 ? "[" + t.host + "]" : t.host;
        boolean defaultPort = (t.tls() && t.port == 443) || (!t.tls() && t.port == 80);
        if (!defaultPort) hostHeader += ":" + t.port;
        String head = "POST " + path + " HTTP/1.1\r\n"
                + "Host: " + hostHeader + "\r\n"
                + "User-Agent: CosmiStream-Notifier/" + Main.version() + "\r\n"
                + "Content-Type: application/octet-stream\r\n"
                + "Content-Encoding: aes128gcm\r\n"
                + "TTL: " + TTL_SECONDS + "\r\n"
                + "Urgency: normal\r\n"
                + "Authorization: " + authorization + "\r\n"
                + "Content-Length: " + contentLength + "\r\n"
                + "Connection: close\r\n"
                + "\r\n";
        for (int i = 0; i < head.length(); i++) {
            char c = head.charAt(i);
            // Registration refuses such endpoints and URI parsing rejects raw CR/LF/space; this is defence in depth.
            if (c >= 0x7f) throw new IllegalArgumentException("non-ASCII request line");
        }
        return head.getBytes(StandardCharsets.US_ASCII);
    }

    private int post(EndpointGuard.Target t, byte[] head, byte[] body) throws IOException {
        List<InetAddress> addrs = t.addresses;
        IOException last = null;
        for (int i = 0; i < Math.min(MAX_ADDRESSES, addrs.size()); i++) {
            Socket raw = new Socket();
            // The timeouts below are per read: a server sending a byte now and then would otherwise hold up every device.
            ScheduledFuture<?> deadline = DEADLINES.schedule(() -> {
                try {
                    raw.close(); // ends whatever the delivery is waiting for
                } catch (IOException ignored) {
                    // closed already
                }
            }, deadlineMs, TimeUnit.MILLISECONDS);
            try {
                raw.connect(new InetSocketAddress(addrs.get(i), t.port), CONNECT_TIMEOUT_MS);
            } catch (IOException e) {
                last = e;
                deadline.cancel(false);
                raw.close();
                continue;
            }
            try (Socket s = t.tls() ? wrapTls(raw, t) : raw) {
                s.setSoTimeout(READ_TIMEOUT_MS);
                OutputStream out = s.getOutputStream();
                out.write(head);
                out.write(body);
                out.flush();
                return readStatus(s.getInputStream());
            } finally {
                deadline.cancel(false);
                raw.close();
            }
        }
        throw last != null ? last : new IOException("no address");
    }

    private Socket wrapTls(Socket raw, EndpointGuard.Target t) throws IOException {
        SSLSocket s = (SSLSocket) tls.createSocket(raw, t.host, t.port, true);
        SSLParameters p = s.getSSLParameters();
        p.setEndpointIdentificationAlgorithm("HTTPS"); // verify the certificate against the original host name
        if (!isIpLiteral(t.host)) {
            String sni = t.host.endsWith(".") ? t.host.substring(0, t.host.length() - 1) : t.host;
            p.setServerNames(List.of(new SNIHostName(sni)));
        }
        p.setApplicationProtocols(new String[] {"http/1.1"});
        s.setSSLParameters(p);
        s.startHandshake();
        return s;
    }

    private static boolean isIpLiteral(String host) {
        return host.indexOf(':') >= 0 || host.matches("[0-9.]+");
    }

    /**
     * Reads {@code HTTP/1.x NNN …} and returns the final status code (interim 1xx responses are skipped);
     * headers and body are discarded.
     */
    static int readStatus(InputStream in) throws IOException {
        for (int interim = 0; interim < 5; interim++) {
            String s = readLine(in);
            if (!s.startsWith("HTTP/1.") || s.length() < 12 || s.charAt(8) != ' ') throw new IOException("bad status line");
            int status;
            try {
                status = Integer.parseInt(s.substring(9, 12));
            } catch (NumberFormatException e) {
                throw new IOException("bad status line");
            }
            if (status < 100 || status > 599) throw new IOException("bad status");
            if (status >= 200) return status;
            for (int n = 0; n < 100 && !readLine(in).isEmpty(); n++) { /* skip interim headers */ }
        }
        throw new IOException("too many interim responses");
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != '\n') {
            if (c == -1) {
                if (line.size() == 0) throw new IOException("connection closed");
                break;
            }
            if (line.size() >= 8192) throw new IOException("response line too long");
            line.write(c);
        }
        return line.toString(StandardCharsets.US_ASCII).trim();
    }

    /** VAPID audience: the origin of the push resource. */
    static String audience(URI uri) {
        String scheme = uri.getScheme().toLowerCase();
        int port = uri.getPort();
        boolean defaultPort = port == -1 || (scheme.equals("https") && port == 443) || (scheme.equals("http") && port == 80);
        return scheme + "://" + uri.getHost().toLowerCase() + (defaultPort ? "" : ":" + port);
    }
}
