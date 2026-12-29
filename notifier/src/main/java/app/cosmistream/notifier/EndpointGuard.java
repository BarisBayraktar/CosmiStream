/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Set;

/**
 * SSRF guard for push endpoints.
 *
 * <p>Unless private endpoints are allowed ({@code NOTIFIER_ALLOW_PRIVATE_ENDPOINTS=true}): {@code https} only,
 * port 443 (or one of {@code NOTIFIER_ALLOWED_PORTS}), and every address the host resolves to must be a public
 * unicast address. {@link #resolve} returns the validated addresses so that the caller connects to exactly those
 * (no second DNS lookup, hence no DNS-rebinding window).
 */
public final class EndpointGuard {
    public static final Set<Integer> DEFAULT_PORTS = Set.of(443);

    private EndpointGuard() {}

    /** A validated endpoint: the URI plus the (already checked) addresses to connect to. */
    public static final class Target {
        public final URI uri;
        /** Host name as used for SNI, certificate verification and the Host header (IPv6 without brackets). */
        public final String host;
        public final int port;
        public final List<InetAddress> addresses;

        Target(URI uri, String host, int port, List<InetAddress> addresses) {
            this.uri = uri;
            this.host = host;
            this.port = port;
            this.addresses = addresses;
        }

        public boolean tls() {
            return "https".equalsIgnoreCase(uri.getScheme());
        }
    }

    /** {@link #validate(String, boolean, Set)} with the default port allowlist (443). */
    public static URI validate(String endpoint, boolean allowPrivate) {
        return validate(endpoint, allowPrivate, DEFAULT_PORTS);
    }

    /** Returns the parsed URI or throws {@link IllegalArgumentException} with a client-safe message. */
    public static URI validate(String endpoint, boolean allowPrivate, Set<Integer> allowedPorts) {
        URI uri = parse(endpoint, allowPrivate, allowedPorts);
        resolve(uri, allowPrivate);
        return uri;
    }

    /** Parses and validates the endpoint and resolves its host once; connect only to the returned addresses. */
    public static Target target(String endpoint, boolean allowPrivate, Set<Integer> allowedPorts) {
        URI uri = parse(endpoint, allowPrivate, allowedPorts);
        List<InetAddress> addrs = resolve(uri, allowPrivate);
        String host = bareHost(uri);
        int port = uri.getPort() != -1 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
        return new Target(uri, host, port, addrs);
    }

    private static URI parse(String endpoint, boolean allowPrivate, Set<Integer> allowedPorts) {
        if (endpoint == null || endpoint.isBlank()) throw new IllegalArgumentException("endpoint is required");
        if (endpoint.length() > 2048) throw new IllegalArgumentException("endpoint is too long");
        URI uri;
        try {
            uri = new URI(endpoint);
        } catch (Exception e) {
            throw new IllegalArgumentException("endpoint is not a valid URL");
        }
        // Java accepts letters like é in a path; HTTP doesn't, and the request couldn't be sent.
        if (!endpoint.chars().allMatch(c -> c > 0x20 && c < 0x7f)) throw new IllegalArgumentException("endpoint must be ASCII");
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (allowPrivate) {
            if (!scheme.equals("https") && !scheme.equals("http")) {
                throw new IllegalArgumentException("endpoint must be an http(s) URL");
            }
        } else if (!scheme.equals("https")) {
            throw new IllegalArgumentException(
                    "endpoint must be an https URL (set NOTIFIER_ALLOW_PRIVATE_ENDPOINTS=true to allow http)");
        }
        if (uri.getHost() == null || uri.getHost().isEmpty()) throw new IllegalArgumentException("endpoint has no host");
        if (uri.getRawUserInfo() != null) throw new IllegalArgumentException("endpoint must not contain credentials");
        if (uri.getRawFragment() != null) throw new IllegalArgumentException("endpoint must not contain a fragment");
        String host = bareHost(uri);
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c <= 0x20 || c >= 0x7f) throw new IllegalArgumentException("endpoint host is invalid");
        }
        if (!allowPrivate) {
            int port = uri.getPort() == -1 ? 443 : uri.getPort();
            if (!allowedPorts.contains(port)) {
                throw new IllegalArgumentException("endpoint port " + port
                        + " is not allowed (allowed: " + allowedPorts + "; see NOTIFIER_ALLOWED_PORTS)");
            }
        }
        return uri;
    }

    private static String bareHost(URI uri) {
        String h = uri.getHost();
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length() - 1);
        return h;
    }

    /** Resolves the host once; unless {@code allowPrivate}, rejects it if <em>any</em> address is non-public. */
    static List<InetAddress> resolve(URI uri, boolean allowPrivate) {
        InetAddress[] addrs;
        try {
            addrs = InetAddress.getAllByName(bareHost(uri));
        } catch (UnknownHostException | SecurityException e) {
            throw new IllegalArgumentException("endpoint host does not resolve");
        }
        if (addrs.length == 0) throw new IllegalArgumentException("endpoint host does not resolve");
        if (!allowPrivate) {
            for (InetAddress a : addrs) {
                if (isPrivate(a)) {
                    throw new IllegalArgumentException(
                            "endpoint resolves to a private or loopback address (set NOTIFIER_ALLOW_PRIVATE_ENDPOINTS=true to allow)");
                }
            }
        }
        return List.of(addrs);
    }

    /** True for anything that is not a globally routable unicast address. */
    static boolean isPrivate(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address) return isPrivate4(b[0] & 0xff, b[1] & 0xff, b[2] & 0xff);
        if (a instanceof Inet6Address) {
            int w0 = ((b[0] & 0xff) << 8) | (b[1] & 0xff);
            int w1 = ((b[2] & 0xff) << 8) | (b[3] & 0xff);
            int w2 = ((b[4] & 0xff) << 8) | (b[5] & 0xff);
            if ((b[0] & 0xfe) == 0xfc) return true;                 // fc00::/7 unique local
            if ((b[0] & 0xff) == 0xfe && (b[1] & 0xc0) == 0xc0) return true; // fec0::/10 site-local (deprecated)
            if ((b[0] & 0xff) == 0xff) return true;                 // ff00::/8 multicast
            if (w0 == 0x2001 && w1 < 0x0200) return true;           // 2001::/23 IETF protocol assignments:
                                                                    //   Teredo 2001::/32, benchmarking 2001:2::/48,
                                                                    //   ORCHID 2001:10::/28, 2001:20::/28, …
            if (w0 == 0x2001 && w1 == 0x0db8) return true;          // 2001:db8::/32 documentation
            if ((w0 & 0xfff0) == 0x3ff0) return true;               // 3fff::/20 documentation (RFC 9637)
            if (w0 == 0x0100 && w1 == 0 && w2 == 0 && b[6] == 0 && b[7] == 0) return true; // 100::/64 discard-only
            if (w0 == 0x0064 && w1 == 0xff9b && w2 == 0x0001) return true; // 64:ff9b:1::/48 local-use NAT64
            if (w0 == 0x2002) return isPrivate4(b[2] & 0xff, b[3] & 0xff, b[4] & 0xff); // 6to4 embeds an IPv4 address
            boolean first10Zero = true;
            for (int i = 0; i < 10; i++) if (b[i] != 0) first10Zero = false;
            boolean compat = first10Zero && b[10] == 0 && b[11] == 0;                           // ::a.b.c.d (deprecated)
            boolean mapped = first10Zero && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff;  // ::ffff:a.b.c.d
            boolean translated = true;                                                          // ::ffff:0:a.b.c.d
            for (int i = 0; i < 8; i++) if (b[i] != 0) translated = false;
            translated = translated && (b[8] & 0xff) == 0xff && (b[9] & 0xff) == 0xff && b[10] == 0 && b[11] == 0;
            boolean nat64 = w0 == 0x0064 && w1 == 0xff9b;           // 64:ff9b::/96 well-known NAT64
            if (nat64) for (int i = 4; i < 12; i++) if (b[i] != 0) return true; // only the /96 is defined
            if (compat || mapped || translated || nat64) {
                try {
                    InetAddress v4 = InetAddress.getByAddress(new byte[] {b[12], b[13], b[14], b[15]});
                    return isPrivate(v4);
                } catch (UnknownHostException e) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    private static boolean isPrivate4(int o0, int o1, int o2) {
        return o0 == 0                                   // 0.0.0.0/8 "this network"
                || o0 == 10                              // 10.0.0.0/8
                || o0 == 127                             // 127.0.0.0/8 loopback
                || (o0 == 100 && (o1 & 0xc0) == 64)      // 100.64.0.0/10 CGNAT
                || (o0 == 169 && o1 == 254)              // 169.254.0.0/16 link-local (cloud metadata)
                || (o0 == 172 && (o1 & 0xf0) == 16)      // 172.16.0.0/12
                || (o0 == 192 && o1 == 168)              // 192.168.0.0/16
                || (o0 == 192 && o1 == 0 && o2 == 0)     // 192.0.0.0/24 IETF protocol assignments
                || (o0 == 192 && o1 == 0 && o2 == 2)     // 192.0.2.0/24 TEST-NET-1
                || (o0 == 192 && o1 == 88 && o2 == 99)   // 192.88.99.0/24 6to4 relay anycast (deprecated)
                || (o0 == 198 && (o1 & 0xfe) == 18)      // 198.18.0.0/15 benchmarking
                || (o0 == 198 && o1 == 51 && o2 == 100)  // 198.51.100.0/24 TEST-NET-2
                || (o0 == 203 && o1 == 0 && o2 == 113)   // 203.0.113.0/24 TEST-NET-3
                || o0 >= 224;                            // 224.0.0.0/4 multicast, 240.0.0.0/4 reserved + broadcast
    }
}
