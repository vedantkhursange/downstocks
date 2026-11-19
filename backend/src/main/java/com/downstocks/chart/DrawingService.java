package com.downstocks.chart;

import com.downstocks.user.CurrentUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Each user's chart drawings, one JSON array per instrument, stored in the database. */
@Service
public class DrawingService {
  static final int MAX_CHARS = 500_000;

  @Entity(name = "ChartDrawings")
  @Table(name = "chart_drawing")
  public static class ChartDrawings {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long userId;

    @Column(length = 200)
    public String instrumentKey;

    public String json;

    public Instant updatedAt;
  }

  public interface Store extends JpaRepository<ChartDrawings, Long> {
    Optional<ChartDrawings> findByUserIdAndInstrumentKey(Long userId, String instrumentKey);
  }

  private final Store store;

  public DrawingService(Store store) {
    this.store = store;
  }

  /** The saved drawings as a JSON array, or null when this chart has never been saved. */
  public String get(long userId, String key) {
    return store.findByUserIdAndInstrumentKey(userId, key).map(d -> d.json).orElse(null);
  }

  @Transactional
  public void save(long userId, String key, String json) {
    if (key == null || key.isBlank() || key.length() > 200) throw new IllegalArgumentException("Bad instrument key");
    if (json == null || !json.trim().startsWith("[")) throw new IllegalArgumentException("Drawings must be a JSON array");
    if (json.length() > MAX_CHARS) throw new IllegalArgumentException("Too many drawings on one chart");
    ChartDrawings d = store.findByUserIdAndInstrumentKey(userId, key).orElseGet(ChartDrawings::new);
    d.userId = userId;
    d.instrumentKey = key;
    d.json = json;
    d.updatedAt = Instant.now();
    store.save(d);
  }

  @RestController
  @RequestMapping("/api/drawings")
  public static class Api {
    private final DrawingService drawings;

    public Api(DrawingService drawings) {
      this.drawings = drawings;
    }

    @GetMapping
    public Map<String, Object> get(@RequestParam String key) {
      String json = drawings.get(CurrentUser.id(), key);
      return json == null ? Map.of("saved", false) : Map.of("saved", true, "json", json);
    }

    @PutMapping
    public Map<String, Object> put(@RequestParam String key, @RequestBody String json) {
      drawings.save(CurrentUser.id(), key, json);
      return Map.of("ok", true);
    }
  }
}
