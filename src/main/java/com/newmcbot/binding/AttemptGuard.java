package com.newmcbot.binding;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 连续输错验证码后的临时锁定。
 */
public final class AttemptGuard {

    private final int maxAttempts;
    private final long windowMillis;
    private final Map<String, State> states = new ConcurrentHashMap<>();

    public AttemptGuard(int maxAttempts, long windowMillis) {
        this.maxAttempts = Math.max(1, maxAttempts);
        this.windowMillis = Math.max(60_000L, windowMillis);
    }

    public synchronized boolean isBlocked(String key) {
        State state = states.get(key);
        if (state == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (state.blockedUntil > now) {
            return true;
        }
        if (now - state.windowStart > windowMillis) {
            states.remove(key);
        }
        return false;
    }

    public synchronized void recordFailure(String key) {
        long now = System.currentTimeMillis();
        State state = states.computeIfAbsent(key, k -> new State(now));
        if (now - state.windowStart > windowMillis) {
            state.windowStart = now;
            state.failures = 0;
        }
        state.failures++;
        if (state.failures >= maxAttempts) {
            state.blockedUntil = now + windowMillis;
            state.failures = 0;
            state.windowStart = now;
        }
    }

    public synchronized void reset(String key) {
        states.remove(key);
    }

    public synchronized void cleanup() {
        long now = System.currentTimeMillis();
        states.entrySet().removeIf(entry -> {
            State state = entry.getValue();
            return state.blockedUntil < now && now - state.windowStart > windowMillis;
        });
    }

    private static final class State {
        private int failures;
        private long windowStart;
        private long blockedUntil;

        private State(long now) {
            this.windowStart = now;
        }
    }
}
