package com.downstocks.chart;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import java.time.Instant;
import java.util.Map;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chart drawings, saved per instrument in the database next to orders and trades, so they survive
 * restarts and show up in any browser or on any address the app is opened from.
 */
@Service
public class DrawingService {
  static final int MAX_CHARS = 500_000;

  @Entity
  public static class ChartDrawings {
    @Id
    @Column(length = 200)
    public String instrumentKey;

    @Lob
    @Column(columnDefinition = "CLOB")
    public String json;

    public Instant updatedAt;
  }

  public interface Store extends JpaRepository<ChartDrawings, String> {}

  private final Store store;

  public DrawingService(Store store) {
    this.store = store;
  }

  /** The saved drawings as a JSON array, or null when this chart has never been saved. */
  public String get(String key) {
    return store.findById(key).map(d -> d.json).orElse(null);
  }

  @Transactional
  public void save(String key, String json) {
    if (key == null || key.isBlank() || key.length() > 200) throw new IllegalArgumentException("Bad instrument key");
    if (json == null || !json.trim().startsWith("[")) throw new IllegalArgumentException("Drawings must be a JSON array");
    if (json.length() > MAX_CHARS) throw new IllegalArgumentException("Too many drawings on one chart");
    ChartDrawings d = store.findById(key).orElseGet(ChartDrawings::new);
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
      String json = drawings.get(key);
      return json == null ? Map.of("saved", false) : Map.of("saved", true, "json", json);
    }

    @PutMapping
    public Map<String, Object> put(@RequestParam String key, @RequestBody String json) {
      drawings.save(key, json);
      return Map.of("ok", true);
    }
  }
}
