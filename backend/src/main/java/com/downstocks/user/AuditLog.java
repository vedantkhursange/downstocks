package com.downstocks.user;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;

/** Security-relevant events per user (sign-up, login, contact change, admin actions). Not every click. */
@Service
public class AuditLog {
  @Entity(name = "AuditEntry")
  @Table(name = "audit_log")
  public static class Entry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long userId;
    public String action;
    public String detail;
    public Instant time;
  }

  public interface Entries extends JpaRepository<Entry, Long> {
    List<Entry> findTop50ByUserIdOrderByIdDesc(Long userId);
  }

  private final Entries entries;

  public AuditLog(Entries entries) {
    this.entries = entries;
  }

  public void log(Long userId, String action, String detail) {
    Entry e = new Entry();
    e.userId = userId;
    e.action = action;
    e.detail = detail == null ? null : detail.substring(0, Math.min(300, detail.length()));
    e.time = Instant.now();
    entries.save(e);
  }

  public List<Entry> recent(long userId) {
    return entries.findTop50ByUserIdOrderByIdDesc(userId);
  }
}
