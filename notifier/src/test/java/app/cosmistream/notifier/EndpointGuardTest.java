package app.cosmistream.notifier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.net.InetAddress;
import java.util.Set;
import org.junit.Test;

public class EndpointGuardTest {
    private static boolean priv(String literal) throws Exception {
        return EndpointGuard.isPrivate(InetAddress.getByName(literal));
    }

    private static void rejected(String endpoint, boolean allowPrivate, String messagePart) {
        try {
            EndpointGuard.validate(endpoint, allowPrivate);
            fail("accepted " + endpoint);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(messagePart));
        }
    }

    @Test
    public void blocksNonPublicIpv4() throws Exception {
        for (String a : new String[] {"0.1.2.3", "10.1.2.3", "100.64.0.1", "100.127.255.255", "127.0.0.1",
                "169.254.169.254", "172.16.0.1", "172.31.255.255", "192.0.0.8", "192.0.2.1", "192.88.99.1",
                "192.168.1.1", "198.18.0.1", "198.19.255.255", "198.51.100.7", "203.0.113.9", "224.0.0.1",
                "239.255.255.250", "240.0.0.1", "255.255.255.255"}) {
            assertTrue(a, priv(a));
        }
        for (String a : new String[] {"1.1.1.1", "8.8.8.8", "100.63.255.255", "100.128.0.1", "172.32.0.1",
                "192.0.1.1", "192.88.98.1", "198.20.0.1", "203.0.114.1", "223.255.255.254"}) {
            assertFalse(a, priv(a));
        }
    }

    @Test
    public void blocksNonPublicIpv6() throws Exception {
        for (String a : new String[] {"::", "::1", "fe80::1", "fec0::1", "fc00::1", "fd12:3456::1", "ff02::1",
                // IPv4-mapped / -compatible / -translated with a private IPv4 inside
                "::ffff:127.0.0.1", "::ffff:10.0.0.1", "::127.0.0.1", "::10.0.0.1", "::ffff:0:192.168.0.1",
                // NAT64: well-known prefix with private IPv4; local-use prefix always; malformed /96
                "64:ff9b::7f00:1", "64:ff9b::a9fe:a9fe", "64:ff9b:1::1", "64:ff9b:1:abcd::8.8.8.8", "64:ff9b:0:1::808:808",
                // 6to4 with private embedded IPv4
                "2002:7f00:1::", "2002:a00:1::1", "2002:a9fe:a9fe::1", "2002:c0a8:101::",
                // Teredo, benchmarking, ORCHID, documentation, discard-only
                "2001::1", "2001:0:4136:e378::1", "2001:2::1", "2001:10::1", "2001:20::1", "2001:db8::1",
                "3fff::1", "3fff:fff:ffff::1", "100::1"}) {
            assertTrue(a, priv(a));
        }
        for (String a : new String[] {"2606:4700:4700::1111", "2001:4860:4860::8888", "2a00:1450::1",
                "::ffff:8.8.8.8", "64:ff9b::808:808", "2002:808:808::1", "2001:200::1", "2001:dba::1", "4000::1"}) {
            assertFalse(a, priv(a));
        }
    }

    @Test
    public void schemeAndPortPolicy() {
        rejected("http://8.8.8.8/up", false, "https");
        rejected("ftp://8.8.8.8/up", false, "https");
        rejected("ftp://8.8.8.8/up", true, "http(s)");
        rejected("https://8.8.8.8:8443/up", false, "port 8443");
        rejected("https://8.8.8.8:80/up", false, "port 80");
        rejected("https://user:pw@8.8.8.8/up", false, "credentials");
        rejected("https://8.8.8.8/up#x", false, "fragment");
        rejected("https://127.0.0.1/up", false, "private");
        rejected("https://[::1]/up", false, "private");
        rejected("https://[2002:7f00:1::]/up", false, "private");
        rejected("https://[64:ff9b::a00:1]/up", false, "private");
        assertEquals("8.8.8.8", EndpointGuard.validate("https://8.8.8.8/up?x=1", false).getHost());
        assertEquals("8.8.8.8", EndpointGuard.validate("https://8.8.8.8:443/up", false).getHost());
        EndpointGuard.validate("https://8.8.8.8:8443/up", false, Set.of(443, 8443));
        // Private endpoints allowed: http, other ports and loopback are fine
        EndpointGuard.validate("http://127.0.0.1:8080/up", true);
        EndpointGuard.validate("https://[::1]:2586/up", true);
    }

    @Test
    public void targetCarriesValidatedAddressesAndOriginalHost() {
        EndpointGuard.Target t = EndpointGuard.target("https://[2606:4700:4700::1111]/up", false, EndpointGuard.DEFAULT_PORTS);
        assertEquals("2606:4700:4700::1111", t.host);
        assertEquals(443, t.port);
        assertTrue(t.tls());
        assertEquals(1, t.addresses.size());
        EndpointGuard.Target l = EndpointGuard.target("http://localhost:2586/up", true, EndpointGuard.DEFAULT_PORTS);
        assertEquals("localhost", l.host);
        assertEquals(2586, l.port);
        assertFalse(l.addresses.isEmpty());
        for (InetAddress a : l.addresses) assertTrue(a.isLoopbackAddress());
    }

    @Test
    public void requestHeadKeepsOriginalHost() {
        EndpointGuard.Target t = EndpointGuard.target("https://[2606:4700:4700::1111]/up/a?b=c", false, EndpointGuard.DEFAULT_PORTS);
        String head = new String(PushSender.requestHead(t, "vapid t=x, k=y", 10), java.nio.charset.StandardCharsets.US_ASCII);
        assertTrue(head, head.startsWith("POST /up/a?b=c HTTP/1.1\r\nHost: [2606:4700:4700::1111]\r\n"));
        assertTrue(head.contains("\r\nContent-Length: 10\r\n"));
        assertTrue(head.endsWith("\r\n\r\n"));
    }
}
