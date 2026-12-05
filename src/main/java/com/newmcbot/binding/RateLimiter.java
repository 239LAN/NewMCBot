package com.newmcbot.binding;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 每个 QQ 用户的滑动窗口限流。
 */
public final class RateLimiter {

    private final int limitPerMinute;
    private final Map<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    public RateLimiter(int limitPerMinute) {
        this.limitPerMinute = Math.max(1, limitPerMinute);
    }

    public synchronized boolean allow(String key) {
        long now = System.currentTimeMillis();
        Deque<Long> queue = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!queue.isEmpty() && now - queue.peekFirst() > 60_000L) {
            queue.pollFirst();
        }
        if (queue.size() >= limitPerMinute) {
            return false;
        }
        queue.addLast(now);
        return true;
    }

    public synchronized void cleanup() {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(entry -> {
            Deque<Long> queue = entry.getValue();
            return queue.isEmpty() || now - queue.peekLast() > 120_000L;
        });
    }
}
