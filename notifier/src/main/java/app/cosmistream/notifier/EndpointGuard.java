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

/** SSRF guard for push endpoints: http(s) only and, unless allowed, no private/loopback targets. */
public final class EndpointGuard {
    private EndpointGuard() {}

    /** Returns the parsed URI or throws {@link IllegalArgumentException} with a client-safe message. */
    public static URI validate(String endpoint, boolean allowPrivate) {
        if (endpoint == null || endpoint.isBlank()) throw new IllegalArgumentException("endpoint is required");
        if (endpoint.length() > 2048) throw new IllegalArgumentException("endpoint is too long");
        URI uri;
        try {
            uri = new URI(endpoint);
        } catch (Exception e) {
            throw new IllegalArgumentException("endpoint is not a valid URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!scheme.equals("https") && !scheme.equals("http")) {
            throw new IllegalArgumentException("endpoint must be an http(s) URL");
        }
        if (uri.getHost() == null || uri.getHost().isEmpty()) throw new IllegalArgumentException("endpoint has no host");
        if (uri.getRawUserInfo() != null) throw new IllegalArgumentException("endpoint must not contain credentials");
        if (uri.getRawFragment() != null) throw new IllegalArgumentException("endpoint must not contain a fragment");
        if (!allowPrivate) {
            InetAddress[] addrs;
            try {
                addrs = InetAddress.getAllByName(uri.getHost());
            } catch (UnknownHostException e) {
                throw new IllegalArgumentException("endpoint host does not resolve");
            }
            for (InetAddress a : addrs) {
                if (isPrivate(a)) {
                    throw new IllegalArgumentException(
                            "endpoint resolves to a private or loopback address (set NOTIFIER_ALLOW_PRIVATE_ENDPOINTS=true to allow)");
                }
            }
        }
        return uri;
    }

    static boolean isPrivate(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address) {
            int o0 = b[0] & 0xff, o1 = b[1] & 0xff, o2 = b[2] & 0xff;
            return o0 == 0                                   // 0.0.0.0/8
                    || (o0 == 100 && (o1 & 0xc0) == 64)      // 100.64.0.0/10 CGNAT
                    || (o0 == 192 && o1 == 0 && o2 == 0)     // 192.0.0.0/24
                    || (o0 == 198 && (o1 & 0xfe) == 18)      // 198.18.0.0/15
                    || o0 >= 240;                            // 240.0.0.0/4 + broadcast
        }
        if (a instanceof Inet6Address) {
            if ((b[0] & 0xfe) == 0xfc) return true;          // fc00::/7 unique local
            boolean nat64 = b[0] == 0 && b[1] == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b;
            boolean mapped = true;                           // ::ffff:a.b.c.d
            for (int i = 0; i < 10; i++) if (b[i] != 0) mapped = false;
            mapped = mapped && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff;
            if (nat64 || mapped) {
                try {
                    return isPrivate(InetAddress.getByAddress(new byte[] {b[12], b[13], b[14], b[15]}));
                } catch (UnknownHostException e) {
                    return true;
                }
            }
        }
        return false;
    }
}
