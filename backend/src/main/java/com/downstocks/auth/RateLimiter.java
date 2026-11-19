package com.downstocks.auth;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * In-memory sliding-window limits ("at most N in the last W ms") for logins, OTP sends and orders.
 * Fine for one app instance; a second instance would need a shared store such as Redis.
 */
@Component
public class RateLimiter {
  /** Thrown when a limit is hit; shown to the user and returned as HTTP 429. */
  public static class TooMany extends RuntimeException {
    public TooMany(String message) {
      super(message);
    }
  }

  private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

  /** Records one hit and throws {@link TooMany} if that goes over the limit. */
  public void check(String key, int max, long windowMs, String message) {
    if (!tryAcquire(key, max, windowMs)) throw new TooMany(message);
  }

  public boolean tryAcquire(String key, int max, long windowMs) {
    long now = System.currentTimeMillis();
    Deque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
    synchronized (q) {
      while (!q.isEmpty() && now - q.peekFirst() >= windowMs) q.pollFirst();
      if (q.size() >= max) return false;
      q.addLast(now);
      return true;
    }
  }

  /** Forgets a key, e.g. failed logins after a successful one. */
  public void reset(String key) {
    hits.remove(key);
  }

  @Scheduled(fixedDelay = 600_000)
  void cleanup() {
    long now = System.currentTimeMillis();
    hits.entrySet().removeIf(e -> {
      synchronized (e.getValue()) {
        Long last = e.getValue().peekLast();
        return last == null || now - last > 24 * 3_600_000L;
      }
    });
  }
}
