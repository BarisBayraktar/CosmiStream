/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.security.KeyPair;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Entry point: HTTP API plus a periodic Cinemeta check that sends UnifiedPush (WebPush) notifications. */
public final class Main {
    private Main() {}

    public static String version() {
        String v = Main.class.getPackage().getImplementationVersion();
        return v == null ? "dev" : v;
    }

    public static void main(String[] args) throws Exception {
        // Bound request/response times of the JDK HTTP server (slow-client protection); must precede its use.
        System.setProperty("sun.net.httpserver.maxReqTime", "30");
        System.setProperty("sun.net.httpserver.maxRspTime", "60");

        Config config;
        try {
            config = Config.fromEnv(System.getenv());
        } catch (IllegalArgumentException e) {
            System.err.println("cosmistream-notifier: " + e.getMessage());
            System.exit(2);
            return;
        }
        Log.debug = config.debug;

        Store store = Store.open(config.dataDir);
        KeyPair vapid = Store.loadOrCreateVapid(config.dataDir);
        PushSender sender = new PushSender(vapid, config.vapidSubject, config.allowPrivateEndpoints, config.allowedPorts);
        long retentionMs = config.deviceRetentionDays * 24L * 60 * 60 * 1000;
        expire(store, retentionMs);
        Cinemeta cinemeta = new Cinemeta(config.cinemetaBaseUrl, 250); // ~4 requests per second
        Checker checker = new Checker(store, sender, cinemeta, System::currentTimeMillis, config.upcomingHours);
        Api api = new Api(config, store, sender);
        int port = api.start();

        Log.info("CosmiStream notifier " + version() + " listening on " + config.bind + ":" + port
                + ", data in " + config.dataDir.toAbsolutePath() + ", " + store.deviceCount() + " devices, check every "
                + config.intervalMinutes + " min, devices expire after " + config.deviceRetentionDays + " days"
                + (config.allowPrivateEndpoints ? ", private endpoints allowed" : ""));

        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "notifier-check");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(() -> {
            try {
                expire(store, retentionMs);
                long start = System.currentTimeMillis();
                Checker.Stats s = checker.runCycle();
                Log.info("check cycle done in " + (System.currentTimeMillis() - start) / 1000 + "s: " + s);
            } catch (Throwable t) {
                Log.warn("check cycle failed: " + t);
            }
        }, config.initialDelaySeconds, config.intervalMinutes * 60, TimeUnit.SECONDS);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Log.info("shutting down");
            scheduler.shutdownNow();
            api.stop();
        }, "notifier-shutdown"));
        Thread.currentThread().join();
    }

    /** Deletes devices that have not refreshed their registration within the retention period. */
    static void expire(Store store, long retentionMs) {
        try {
            int n = store.expireBefore(System.currentTimeMillis() - retentionMs);
            if (n > 0) Log.info("expired " + n + " device(s) not updated in " + retentionMs / 86_400_000L + " days");
        } catch (Exception e) {
            Log.warn("device expiry failed: " + e.getClass().getName());
        }
    }
}
