package com.glag.gmaildashboard.security;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * Counts wrong passwords per address and blocks the address for a while after too many.
 * The same wrong password counts once: a page left open repeats it every few seconds.
 */
class LoginAttempts {
    static final int MAX_FAILURES = 8;
    static final long WINDOW_MS = Duration.ofMinutes(15).toMillis();
    private static final int MAX_ADDRESSES = 10_000;

    private final LongSupplier clock;
    private final Map<String, Attempts> byAddress = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Attempts> eldest) {
            return size() > MAX_ADDRESSES;
        }
    };

    LoginAttempts(LongSupplier clock) {
        this.clock = clock;
    }

    /** Seconds left before this address may try again, 0 when it is not blocked. */
    synchronized long blockedSeconds(String address) {
        Attempts attempts = byAddress.get(network(address));
        if (attempts == null || attempts.failed.size() < MAX_FAILURES) {
            return 0;
        }
        long left = attempts.last + WINDOW_MS - clock.getAsLong();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    synchronized void failed(String address, String credentials) {
        long now = clock.getAsLong();
        Attempts attempts = byAddress.get(network(address));
        if (attempts == null || attempts.last + WINDOW_MS <= now) {
            attempts = new Attempts();
            byAddress.put(network(address), attempts);
        }
        if (attempts.failed.add(credentials.hashCode())) {
            attempts.last = now;
        }
    }

    synchronized void succeeded(String address) {
        byAddress.remove(network(address));
    }

    /** One IPv6 customer owns a whole /64, so changing address inside it must not help. */
    static String network(String address) {
        if (address == null || !address.contains(":")) {
            return String.valueOf(address);
        }
        try {
            byte[] bytes = InetAddress.getByName(address).getAddress();
            return bytes.length == 16 ? HexFormat.of().formatHex(Arrays.copyOf(bytes, 8)) : address;
        } catch (UnknownHostException ex) {
            return address;
        }
    }

    private static final class Attempts {
        private final Set<Integer> failed = new HashSet<>();
        private long last;
    }
}
