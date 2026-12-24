package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finds Chromecast ({@code _googlecast._tcp}) and FCast ({@code _fcast._tcp}) receivers on the LAN with a one-shot
 * mDNS query (RFC 6762 "legacy unicast": the query is sent from an ephemeral port, so responders answer that port
 * directly; no need to join the multicast group or hold port 5353). The query goes out on every up, multicast-capable
 * IPv4 interface (plus the default route), so a VPN or Docker bridge as the default interface doesn't hide the LAN.
 * No dependencies.
 */
final class CastDiscovery {
  private CastDiscovery() {}

  enum Kind { CHROMECAST, FCAST }

  record Device(Kind kind, String name, String host, int port) {
    String label() { return name + "  (" + (kind == Kind.CHROMECAST ? "Chromecast" : "FCast") + " · " + host + ")"; }
  }

  static final int CHROMECAST_PORT = 8009;
  static final int FCAST_PORT = 46899;
  private static final String GOOGLECAST = "_googlecast._tcp.local";
  private static final String FCAST = "_fcast._tcp.local";

  /** Blocks for about {@code timeoutMs}; never throws (an empty list when the network refuses multicast). */
  static List<Device> scan(int timeoutMs) {
    Map<String, String> ptr = new LinkedHashMap<>();         // instance -> service type
    Map<String, String[]> srv = new HashMap<>();             // instance -> {target, port}
    Map<String, String> addr = new HashMap<>();              // host name -> IPv4
    Map<String, String> friendly = new HashMap<>();          // instance -> TXT fn=
    Map<String, String> sourceIp = new HashMap<>();          // instance -> IP the answer came from
    List<DatagramSocket> socks = openSockets();
    long deadline = System.currentTimeMillis() + timeoutMs;
    List<Thread> threads = new ArrayList<>();
    for (DatagramSocket sock : socks) {
      Thread t = new Thread(() -> {
        try (sock) {
          listen(sock, deadline, ptr, srv, addr, friendly, sourceIp);
        }
      }, "cosmistream-mdns");
      t.setDaemon(true);
      t.start();
      threads.add(t);
    }
    for (Thread t : threads) {
      try {
        t.join(Math.max(1, deadline - System.currentTimeMillis() + 500));
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        break;
      }
    }
    for (DatagramSocket sock : socks) sock.close();
    synchronized (ptr) {
      return collect(ptr, srv, addr, friendly, sourceIp);
    }
  }

  /** One socket per up, non-loopback, multicast-capable IPv4 interface, plus an unbound one for the default route. */
  private static List<DatagramSocket> openSockets() {
    List<DatagramSocket> socks = new ArrayList<>();
    try {
      List<NetworkInterface> ifaces = NetworkInterface.networkInterfaces().toList();
      for (NetworkInterface ni : ifaces) {
        try {
          if (!ni.isUp() || ni.isLoopback() || !ni.supportsMulticast()) continue;
        } catch (IOException e) {
          continue;
        }
        for (InetAddress a : ni.inetAddresses().toList()) {
          if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
          try {
            MulticastSocket ms = new MulticastSocket(new InetSocketAddress(a, 0));
            ms.setNetworkInterface(ni);
            ms.setTimeToLive(255);
            socks.add(ms);
          } catch (IOException | RuntimeException ignored) {
            // This interface refuses multicast; the others may still work.
          }
          break; // one address per interface is enough
        }
      }
    } catch (IOException | RuntimeException ignored) {
      // Interface enumeration unavailable: fall back to the default route only.
    }
    try {
      socks.add(new DatagramSocket(new InetSocketAddress(0)));
    } catch (IOException ignored) {
      // No network at all.
    }
    return socks;
  }

  private static void listen(DatagramSocket sock, long deadline, Map<String, String> ptr, Map<String, String[]> srv,
                             Map<String, String> addr, Map<String, String> friendly, Map<String, String> sourceIp) {
    try {
      byte[] q = query(GOOGLECAST, FCAST);
      InetAddress group = InetAddress.getByName("224.0.0.251");
      long nextSend = 0;
      byte[] buf = new byte[9000];
      while (true) {
        long now = System.currentTimeMillis();
        if (now >= deadline) break;
        if (now >= nextSend) { // re-ask a few times: multicast over Wi-Fi drops packets
          try { sock.send(new DatagramPacket(q, q.length, group, 5353)); } catch (IOException ignored) {}
          nextSend = now + 900;
        }
        sock.setSoTimeout((int) Math.max(1, Math.min(nextSend, deadline) - now));
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        try {
          sock.receive(p);
        } catch (SocketTimeoutException e) {
          continue;
        }
        synchronized (ptr) {
          try {
            parse(buf, p.getLength(), p.getAddress().getHostAddress(), ptr, srv, addr, friendly, sourceIp);
          } catch (RuntimeException ignored) {
            // Malformed packet from some other mDNS speaker.
          }
        }
      }
    } catch (IOException ignored) {
      // Socket closed / multicast blocked on this interface: the UI offers manual IP entry.
    }
  }

  private static List<Device> collect(Map<String, String> ptr, Map<String, String[]> srv, Map<String, String> addr,
                                      Map<String, String> friendly, Map<String, String> sourceIp) {
    List<Device> out = new ArrayList<>();
    for (Map.Entry<String, String> e : ptr.entrySet()) {
      String inst = e.getKey();
      Kind kind = e.getValue().equalsIgnoreCase(GOOGLECAST) ? Kind.CHROMECAST : Kind.FCAST;
      String[] s = srv.get(inst);
      String host = s != null ? addr.get(s[0].toLowerCase(Locale.ROOT)) : null;
      if (host == null) host = sourceIp.get(inst);
      if (host == null) continue;
      int port = s != null ? Integer.parseInt(s[1]) : (kind == Kind.CHROMECAST ? CHROMECAST_PORT : FCAST_PORT);
      String name = friendly.get(inst);
      if (name == null || name.isBlank()) {
        name = inst;
        int cut = name.toLowerCase(Locale.ROOT).indexOf("._");
        if (cut > 0) name = name.substring(0, cut);
      }
      Device d = new Device(kind, name, host, port);
      if (out.stream().noneMatch(x -> x.kind() == d.kind() && x.host().equals(d.host()) && x.port() == d.port())) out.add(d);
    }
    return out;
  }

  private static byte[] query(String... names) {
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    b.writeBytes(new byte[]{0, 0, 0, 0, 0, (byte) names.length, 0, 0, 0, 0, 0, 0}); // id 0, flags 0, QDCOUNT
    for (String n : names) {
      for (String label : n.split("\\.")) {
        byte[] l = label.getBytes(StandardCharsets.UTF_8);
        b.write(l.length);
        b.writeBytes(l);
      }
      b.write(0);
      b.writeBytes(new byte[]{0, 12, (byte) 0x80, 1}); // PTR, class IN with the unicast-response bit
    }
    return b.toByteArray();
  }

  private static void parse(byte[] m, int len, String from, Map<String, String> ptr, Map<String, String[]> srv,
                            Map<String, String> addr, Map<String, String> friendly, Map<String, String> sourceIp) {
    int qd = u16(m, 4), an = u16(m, 6), ns = u16(m, 8), ar = u16(m, 10);
    int[] off = {12};
    for (int i = 0; i < qd; i++) { name(m, len, off); off[0] += 4; }
    for (int i = 0; i < an + ns + ar; i++) {
      String rname = name(m, len, off);
      int type = u16(m, off[0]);
      int rdlen = u16(m, off[0] + 8);
      int rd = off[0] + 10;
      if (rd + rdlen > len) return;
      switch (type) {
        case 12 -> { // PTR
          String svc = strip(rname);
          if (svc.equalsIgnoreCase(GOOGLECAST) || svc.equalsIgnoreCase(FCAST)) {
            int[] o = {rd};
            String inst = strip(name(m, len, o));
            ptr.putIfAbsent(inst, svc);
            sourceIp.putIfAbsent(inst, from);
          }
        }
        case 33 -> { // SRV: priority, weight, port, target
          int port = u16(m, rd + 4);
          int[] o = {rd + 6};
          srv.put(strip(rname), new String[]{strip(name(m, len, o)), String.valueOf(port)});
        }
        case 1 -> { // A
          if (rdlen == 4) {
            addr.put(strip(rname).toLowerCase(Locale.ROOT),
                (m[rd] & 255) + "." + (m[rd + 1] & 255) + "." + (m[rd + 2] & 255) + "." + (m[rd + 3] & 255));
          }
        }
        case 16 -> { // TXT
          int p = rd;
          while (p < rd + rdlen) {
            int l = m[p] & 255;
            if (p + 1 + l > rd + rdlen) break;
            String kv = new String(m, p + 1, l, StandardCharsets.UTF_8);
            if (kv.startsWith("fn=")) friendly.put(strip(rname), kv.substring(3));
            p += 1 + l;
          }
        }
        default -> { }
      }
      off[0] = rd + rdlen;
    }
  }

  private static String strip(String n) { return n.endsWith(".") ? n.substring(0, n.length() - 1) : n; }

  private static int u16(byte[] m, int i) { return ((m[i] & 255) << 8) | (m[i + 1] & 255); }

  /** Reads a (possibly compressed) DNS name at {@code off[0]} and advances it past the name. */
  private static String name(byte[] m, int len, int[] off) {
    StringBuilder sb = new StringBuilder();
    int p = off[0];
    boolean jumped = false;
    int guard = 0;
    while (p < len && guard++ < 128) {
      int l = m[p] & 255;
      if (l == 0) { p++; break; }
      if ((l & 0xC0) == 0xC0) {
        int target = ((l & 0x3F) << 8) | (m[p + 1] & 255);
        if (!jumped) off[0] = p + 2;
        jumped = true;
        p = target;
        continue;
      }
      if (sb.length() > 0) sb.append('.');
      sb.append(new String(m, p + 1, l, StandardCharsets.UTF_8));
      p += 1 + l;
    }
    if (!jumped) off[0] = p;
    return sb.toString();
  }
}
