/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Device registry and notification state, persisted atomically as JSON. Thread-safe. */
public final class Store {
    public static final class Follow {
        public final String id;
        public final String type; // "series" | "movie"
        public final String title;
        /** Epoch millis when the follow was first registered; releases at or before this are baselined. */
        public final long since;

        public Follow(String id, String type, String title, long since) {
            this.id = id;
            this.type = type;
            this.title = title;
            this.since = since;
        }

        public String key() {
            return type + ":" + id;
        }
    }

    public static final class Device {
        public final String id;
        public String endpoint;
        public String p256dh;
        public String auth;
        public String lang;
        public long createdAt;
        public long updatedAt;
        public final Map<String, Follow> follows = new LinkedHashMap<>();
        public final Set<String> sent = new LinkedHashSet<>();

        public Device(String id) {
            this.id = id;
        }

        Device copy() {
            Device d = new Device(id);
            d.endpoint = endpoint;
            d.p256dh = p256dh;
            d.auth = auth;
            d.lang = lang;
            d.createdAt = createdAt;
            d.updatedAt = updatedAt;
            d.follows.putAll(follows);
            d.sent.addAll(sent);
            return d;
        }
    }

    private final Path stateFile;
    private final Map<String, Device> devices = new LinkedHashMap<>();

    private Store(Path stateFile) {
        this.stateFile = stateFile;
    }

    public static Store open(Path dataDir) throws IOException {
        ensureDir(dataDir);
        Store s = new Store(dataDir.resolve("state.json"));
        if (Files.exists(s.stateFile)) s.load();
        return s;
    }

    static void ensureDir(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            if (posix()) Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            else Files.createDirectories(dir);
        }
    }

    private static boolean posix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
    }

    // ---------------------------------------------------------------- queries & mutations

    public synchronized int deviceCount() {
        return devices.size();
    }

    public synchronized boolean exists(String id) {
        return devices.containsKey(id);
    }

    public synchronized Device get(String id) {
        Device d = devices.get(id);
        return d == null ? null : d.copy();
    }

    public synchronized List<Device> snapshot() {
        List<Device> out = new ArrayList<>();
        for (Device d : devices.values()) out.add(d.copy());
        return out;
    }

    /**
     * Inserts or updates a device. Existing follows keep their baseline timestamp; new follows are
     * baselined at {@code now}; sent-state of removed follows is dropped.
     */
    public synchronized int upsert(String id, String endpoint, String p256dh, String auth, String lang,
                                   Collection<Follow> requested, long now) throws IOException {
        Device d = devices.get(id);
        if (d == null) {
            d = new Device(id);
            d.createdAt = now;
            devices.put(id, d);
        }
        d.endpoint = endpoint;
        d.p256dh = p256dh;
        d.auth = auth;
        d.lang = lang;
        d.updatedAt = now;
        Map<String, Follow> next = new LinkedHashMap<>();
        for (Follow f : requested) {
            Follow old = d.follows.get(f.key());
            next.put(f.key(), new Follow(f.id, f.type, f.title, old != null ? old.since : now));
        }
        d.follows.clear();
        d.follows.putAll(next);
        Set<String> followedIds = new LinkedHashSet<>();
        for (Follow f : next.values()) followedIds.add(f.id);
        d.sent.removeIf(k -> !followedIds.contains(k.substring(0, Math.max(0, k.indexOf(':')))));
        save();
        return d.follows.size();
    }

    public synchronized boolean delete(String id) throws IOException {
        boolean removed = devices.remove(id) != null;
        if (removed) save();
        return removed;
    }

    /** Deletes the device only if it still uses the given endpoint (it may have re-registered meanwhile). */
    public synchronized boolean deleteIfEndpoint(String id, String endpoint) throws IOException {
        Device d = devices.get(id);
        if (d == null || !d.endpoint.equals(endpoint)) return false;
        devices.remove(id);
        save();
        return true;
    }

    public synchronized void markSent(String id, Collection<String> keys) throws IOException {
        Device d = devices.get(id);
        if (d == null) return;
        d.sent.addAll(keys);
        save();
    }

    // ---------------------------------------------------------------- persistence

    private void load() throws IOException {
        Map<String, Object> root = Json.parseObject(Files.readString(stateFile, StandardCharsets.UTF_8));
        List<Object> list = Json.arr(root, "devices");
        if (list == null) return;
        for (Object o : list) {
            if (!(o instanceof Map)) continue;
            @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
            String id = Json.str(m, "id");
            if (id == null) continue;
            Device d = new Device(id);
            d.endpoint = Json.str(m, "endpoint");
            d.p256dh = Json.str(m, "p256dh");
            d.auth = Json.str(m, "auth");
            d.lang = Json.str(m, "lang");
            Long c = Json.num(m, "createdAt");
            Long u = Json.num(m, "updatedAt");
            d.createdAt = c == null ? 0 : c;
            d.updatedAt = u == null ? 0 : u;
            List<Object> follows = Json.arr(m, "follows");
            if (follows != null) {
                for (Object fo : follows) {
                    if (!(fo instanceof Map)) continue;
                    @SuppressWarnings("unchecked") Map<String, Object> fm = (Map<String, Object>) fo;
                    Long since = Json.num(fm, "since");
                    Follow f = new Follow(Json.str(fm, "id"), Json.str(fm, "type"), Json.str(fm, "title"),
                            since == null ? System.currentTimeMillis() : since);
                    if (f.id != null && f.type != null) d.follows.put(f.key(), f);
                }
            }
            List<Object> sent = Json.arr(m, "sent");
            if (sent != null) for (Object so : sent) if (so instanceof String) d.sent.add((String) so);
            if (d.endpoint != null && d.p256dh != null && d.auth != null) devices.put(id, d);
        }
    }

    private void save() throws IOException {
        List<Object> list = new ArrayList<>();
        for (Device d : devices.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.id);
            m.put("endpoint", d.endpoint);
            m.put("p256dh", d.p256dh);
            m.put("auth", d.auth);
            m.put("lang", d.lang);
            m.put("createdAt", d.createdAt);
            m.put("updatedAt", d.updatedAt);
            List<Object> follows = new ArrayList<>();
            for (Follow f : d.follows.values()) {
                Map<String, Object> fm = new LinkedHashMap<>();
                fm.put("id", f.id);
                fm.put("type", f.type);
                fm.put("title", f.title);
                fm.put("since", f.since);
                follows.add(fm);
            }
            m.put("follows", follows);
            m.put("sent", new ArrayList<>(d.sent));
            list.add(m);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", 1);
        root.put("devices", list);
        writeAtomically(stateFile, Json.write(root).getBytes(StandardCharsets.UTF_8));
    }

    /** Writes to a 0600 temp file in the same directory, fsyncs, then atomically renames over the target. */
    static void writeAtomically(Path target, byte[] data) throws IOException {
        Path dir = target.toAbsolutePath().getParent();
        Path tmp = posix()
                ? Files.createTempFile(dir, "." + target.getFileName(), ".tmp",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
                : Files.createTempFile(dir, "." + target.getFileName(), ".tmp");
        try {
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ch.write(java.nio.ByteBuffer.wrap(data));
                ch.force(true);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    // ---------------------------------------------------------------- VAPID keys

    /** Loads the VAPID key pair from {@code vapid.json}, generating and persisting it on first start. */
    public static KeyPair loadOrCreateVapid(Path dataDir) throws IOException {
        ensureDir(dataDir);
        Path file = dataDir.resolve("vapid.json");
        if (Files.exists(file)) {
            Map<String, Object> m = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
            String pub = Json.str(m, "publicKey");
            String priv = Json.str(m, "privateKey");
            if (pub == null || priv == null) throw new IOException("vapid.json is incomplete");
            return WebPushCrypto.keyPairFromRaw(WebPushCrypto.b64urlDecode(priv), WebPushCrypto.b64urlDecode(pub));
        }
        KeyPair kp = WebPushCrypto.generateKeyPair();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("publicKey", WebPushCrypto.b64url(WebPushCrypto.rawPublicKey((ECPublicKey) kp.getPublic())));
        m.put("privateKey", WebPushCrypto.b64url(WebPushCrypto.rawPrivateKey((ECPrivateKey) kp.getPrivate())));
        writeAtomically(file, Json.write(m).getBytes(StandardCharsets.UTF_8));
        Log.info("generated a new VAPID key pair");
        return kp;
    }
}
