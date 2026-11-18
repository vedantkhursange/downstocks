package com.downstocks.market;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PostConstruct;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Loads the Upstox NSE instruments master once a day and answers lookups and searches. */
@Service
public class InstrumentService {
  private static final Logger log = LoggerFactory.getLogger(InstrumentService.class);
  private static final String MASTER = "https://assets.upstox.com/market-quote/instruments/exchange/NSE.json.gz";

  private final Http http;
  private final Path dataDir;
  private volatile Map<String, Instrument> byKey = Map.of();
  private volatile Map<String, Instrument> equityBySymbol = Map.of();
  private volatile Map<String, List<Instrument>> derivativesByUnderlying = Map.of();

  public InstrumentService(Http http, @Value("${DOWNSTOCKS_DATA:../data}") String dataDir) {
    this.http = http;
    this.dataDir = Path.of(dataDir);
  }

  @PostConstruct
  void load() {
    try {
      Files.createDirectories(dataDir);
      Path cache = dataDir.resolve("instruments-" + LocalDate.now() + ".json.gz");
      byte[] gz;
      if (Files.exists(cache)) {
        gz = Files.readAllBytes(cache);
      } else {
        gz = http.bytes(MASTER);
        Files.write(cache, gz);
        try (var old = Files.list(dataDir)) {
          old.filter(p -> p.getFileName().toString().startsWith("instruments-") && !p.equals(cache))
              .forEach(p -> p.toFile().delete());
        }
      }
      parse(new GZIPInputStream(new ByteArrayInputStream(gz)));
    } catch (Exception e) {
      log.error("Could not load the instruments master; search will be empty", e);
    }
  }

  private void parse(InputStream in) throws IOException {
    long now = System.currentTimeMillis();
    Map<String, Instrument> keys = new HashMap<>();
    Map<String, Instrument> eq = new HashMap<>();
    Map<String, List<Instrument>> fo = new HashMap<>();
    try (JsonParser p = http.json().getFactory().createParser(in)) {
      if (p.nextToken() != JsonToken.START_ARRAY) throw new IOException("Unexpected instruments format");
      while (p.nextToken() == JsonToken.START_OBJECT) {
        JsonNode n = http.json().readTree(p);
        String segment = n.path("segment").asText();
        String type = n.path("instrument_type").asText();
        boolean keep = ("NSE_EQ".equals(segment) && ("EQ".equals(type) || "BE".equals(type)))
            || "NSE_INDEX".equals(segment)
            || ("NSE_FO".equals(segment) && n.path("expiry").asLong() >= now - 86_400_000L);
        if (!keep) continue;
        String t = "NSE_INDEX".equals(segment) ? "INDEX" : "BE".equals(type) ? "EQ" : type;
        String symbol = "INDEX".equals(t) ? n.path("name").asText() : n.path("trading_symbol").asText();
        Instrument ins = new Instrument(
            n.path("instrument_key").asText(),
            symbol,
            n.path("name").asText(),
            segment,
            t,
            Math.max(1, n.path("lot_size").asInt(1)),
            n.path("tick_size").asDouble(5) / 100.0,
            n.path("expiry").asLong(0),
            n.path("strike_price").asDouble(0),
            n.path("underlying_symbol").asText(""),
            n.path("underlying_key").asText(""));
        keys.put(ins.key(), ins);
        if ("EQ".equals(t)) eq.put(ins.symbol(), ins);
        if (ins.isDerivative()) fo.computeIfAbsent(ins.underlying(), k -> new ArrayList<>()).add(ins);
      }
    }
    Instrument sensex = new Instrument("BSE_INDEX|SENSEX", "SENSEX", "SENSEX", "BSE_INDEX", "INDEX", 1, 0.01, 0, 0, "", "");
    keys.put(sensex.key(), sensex);
    fo.values().forEach(l -> l.sort(Comparator.comparingLong(Instrument::expiry).thenComparingDouble(Instrument::strike)));
    byKey = keys;
    equityBySymbol = eq;
    derivativesByUnderlying = fo;
    log.info("Loaded {} instruments ({} equities, {} F&O underlyings)", keys.size(), eq.size(), fo.size());
  }

  public Instrument get(String key) {
    return byKey.get(key);
  }

  public Instrument equity(String symbol) {
    return equityBySymbol.get(symbol.toUpperCase());
  }

  public Collection<Instrument> equities() {
    return equityBySymbol.values();
  }

  public List<Instrument> derivatives(String underlying) {
    return derivativesByUnderlying.getOrDefault(underlying.toUpperCase(), List.of());
  }

  public List<String> optionUnderlyings() {
    return new ArrayList<>(new TreeSet<>(derivativesByUnderlying.keySet()));
  }

  /** Search by symbol or name: stocks first, then indices, then futures and options. */
  public List<Instrument> search(String query, int limit) {
    String q = query.trim().toUpperCase();
    if (q.isEmpty()) return List.of();
    List<Scored> hits = new ArrayList<>();
    for (Instrument i : byKey.values()) {
      String sym = i.symbol().toUpperCase();
      int score;
      if (i.isDerivative()) {
        if (!sym.startsWith(q)) continue;
        score = 50 + ("FUT".equals(i.type()) ? 0 : 10);
      } else if (sym.equals(q)) {
        score = 0;
      } else if (sym.startsWith(q)) {
        score = i.isIndex() ? 3 : 1;
      } else if (i.name().toUpperCase().contains(q)) {
        score = i.isIndex() ? 6 : 5;
      } else {
        continue;
      }
      hits.add(new Scored(i, score));
    }
    hits.sort(Comparator.comparingInt(Scored::score)
        .thenComparingLong(s -> s.ins().expiry())
        .thenComparingDouble(s -> s.ins().strike())
        .thenComparing(s -> s.ins().symbol()));
    return hits.stream().limit(limit).map(Scored::ins).toList();
  }

  private record Scored(Instrument ins, int score) {}
}
