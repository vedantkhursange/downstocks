package com.downstocks.trading;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.springframework.stereotype.Component;

/** Recent order notifications for the UI's toasts, kept in memory. Each user only sees their own. */
@Component
public class Events {
  public record Event(long id, long time, String level, String text, Long orderId) {}

  private record Owned(long userId, Event e) {}

  private static final int KEEP = 5_000;
  private final Deque<Owned> recent = new ArrayDeque<>();
  private long next = 1;

  public synchronized void add(long userId, String level, String text, Long orderId) {
    recent.addLast(new Owned(userId, new Event(next++, System.currentTimeMillis(), level, text, orderId)));
    while (recent.size() > KEEP) recent.removeFirst();
  }

  public synchronized List<Event> after(long userId, long id) {
    List<Event> out = new ArrayList<>();
    for (Owned o : recent) if (o.userId == userId && o.e.id() > id) out.add(o.e);
    return out;
  }

  public synchronized long lastId() {
    return next - 1;
  }

  public synchronized void forget(long userId) {
    recent.removeIf(o -> o.userId == userId);
  }
}
