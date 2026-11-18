package com.downstocks.trading;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.springframework.stereotype.Component;

/** Recent order notifications for the UI's toasts, kept in memory. */
@Component
public class Events {
  public record Event(long id, long time, String level, String text, Long orderId) {}

  private final Deque<Event> recent = new ArrayDeque<>();
  private long next = 1;

  public synchronized void add(String level, String text, Long orderId) {
    recent.addLast(new Event(next++, System.currentTimeMillis(), level, text, orderId));
    while (recent.size() > 200) recent.removeFirst();
  }

  public synchronized List<Event> after(long id) {
    List<Event> out = new ArrayList<>();
    for (Event e : recent) if (e.id() > id) out.add(e);
    return out;
  }

  public synchronized long lastId() {
    return next - 1;
  }
}
