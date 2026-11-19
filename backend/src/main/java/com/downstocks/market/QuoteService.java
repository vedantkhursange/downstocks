package com.downstocks.market;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Keeps live prices for every instrument someone needs. Stocks and indices come from Yahoo
 * (near real time); futures and options come from Upstox's public 1-minute candles.
 */
@Service
public class QuoteService {
  private static final Logger log = LoggerFactory.getLogger(QuoteService.class);
  private static final String UPSTOX = "https://api.upstox.com/v3/historical-candle";
  private static final long WANT_MS = 60_000;
  private static final int BATCH = 16;

  private final Http http;
  private final InstrumentService instruments;
  private final MarketHours hours;
  private final ObjectProvider<QuoteDemand> demands;
  private final Map<String, Quote> quotes = new ConcurrentHashMap<>();
  private final Map<String, Long> wanted = new ConcurrentHashMap<>();
  /** Previous session per instrument: {close, volume, oi}. */
  private final Map<String, double[]> prevCloses = new ConcurrentHashMap<>();
  private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
  private final ExecutorService pool = Executors.newFixedThreadPool(8);
  private volatile LocalDate prevCloseDay = LocalDate.MIN;

  public QuoteService(Http http, InstrumentService instruments, MarketHours hours, ObjectProvider<QuoteDemand> demands) {
    this.http = http;
    this.instruments = instruments;
    this.hours = hours;
    this.demands = demands;
  }

  /** Latest quote, fetching it now if we have never seen this instrument. */
  public Quote get(String key) {
    wanted.put(key, System.currentTimeMillis());
    Quote q = quotes.get(key);
    if (q == null) {
      refresh(key);
      q = quotes.get(key);
    }
    return q;
  }

  public Map<String, Quote> getAll(Collection<String> keys) {
    Map<String, Quote> out = new LinkedHashMap<>();
    List<String> missing = new ArrayList<>();
    long now = System.currentTimeMillis();
    for (String k : keys) {
      wanted.put(k, now);
      Quote q = quotes.get(k);
      if (q != null) out.put(k, q);
      else missing.add(k);
    }
    if (!missing.isEmpty()) {
      CompletableFuture<?>[] jobs = missing.stream()
          .map(k -> CompletableFuture.runAsync(() -> refresh(k), pool))
          .toArray(CompletableFuture[]::new);
      try {
        CompletableFuture.allOf(jobs).get(8, TimeUnit.SECONDS);
      } catch (Exception ignored) {
        // Whatever arrived in time is returned; the rest shows up on the next poll.
      }
      for (String k : missing) {
        Quote q = quotes.get(k);
        if (q != null) out.put(k, q);
      }
    }
    return out;
  }

  public int cachedCount() {
    return quotes.size();
  }

  /** Cached quote only, without marking demand or fetching. */
  public Quote peek(String key) {
    return quotes.get(key);
  }

  private final Set<String> overridden = ConcurrentHashMap.newKeySet();

  /** Practice mode only: pin a price by hand to test fills while the market is closed. */
  public Quote override(String key, double ltp) {
    if (!hours.alwaysOpen()) throw new IllegalStateException("Price overrides only work in practice mode");
    Quote old = get(key);
    double prev = old == null ? ltp : old.prevClose();
    Quote q = new Quote(key, ltp, prev, old == null ? ltp : old.open(), Math.max(ltp, old == null ? ltp : old.high()),
        Math.min(ltp, old == null ? ltp : old.low()), old == null ? 0 : old.volume(), 0, System.currentTimeMillis(), "manual");
    overridden.add(key);
    quotes.put(key, q);
    return q;
  }

  public void clearOverride(String key) {
    overridden.remove(key);
    refresh(key);
  }

  @Scheduled(fixedDelayString = "${downstocks.quote-interval-ms:2000}", initialDelay = 3000)
  void tick() {
    long now = System.currentTimeMillis();
    Set<String> keys = new HashSet<>();
    wanted.entrySet().removeIf(e -> now - e.getValue() > WANT_MS);
    keys.addAll(wanted.keySet());
    Set<String> pinned = new HashSet<>();
    demands.orderedStream().forEach(d -> pinned.addAll(d.keysNeedingQuotes()));
    keys.addAll(pinned);
    // Open orders and positions refresh fastest; screens a bit slower; nothing moves after hours.
    boolean open = hours.isOpen();
    List<String> due = keys.stream()
        .filter(k -> !inFlight.contains(k))
        .filter(k -> {
          Quote q = quotes.get(k);
          long age = q == null ? Long.MAX_VALUE : now - q.updated();
          Instrument i = instruments.get(k);
          long need = !open ? 60_000 : pinned.contains(k) ? 2_500 : 5_000;
          if (i != null && i.isDerivative()) need = Math.max(need, 5_000);
          return age >= need;
        })
        .sorted(Comparator.comparingLong(k -> quotes.containsKey(k) ? quotes.get(k).updated() : 0))
        .limit(BATCH)
        .toList();
    for (String k : due) {
      inFlight.add(k);
      pool.submit(() -> {
        try {
          refresh(k);
        } finally {
          inFlight.remove(k);
        }
      });
    }
  }

  private void refresh(String key) {
    Instrument ins = instruments.get(key);
    if (ins == null || overridden.contains(key)) return;
    try {
      Quote q = ins.yahooSymbol() != null ? fromYahoo(ins) : fromUpstox(ins);
      if (q != null) quotes.put(key, q);
    } catch (Exception e) {
      log.debug("Quote refresh failed for {}: {}", key, e.getMessage());
      if (ins.yahooSymbol() != null) {
        try {
          Quote q = fromUpstox(ins);
          if (q != null) quotes.put(key, q);
        } catch (Exception ignored) {
          // Keep the last good quote.
        }
      }
    }
  }

  private Quote fromYahoo(Instrument ins) throws Exception {
    String sym = URLEncoder.encode(ins.yahooSymbol(), StandardCharsets.UTF_8).replace("+", "%20");
    JsonNode r = http.getJson("https://query1.finance.yahoo.com/v8/finance/chart/" + sym + "?interval=1m&range=1d")
        .path("chart").path("result").path(0);
    JsonNode m = r.path("meta");
    if (m.isMissingNode() || !m.has("regularMarketPrice")) return null;
    double ltp = m.path("regularMarketPrice").asDouble();
    double prev = m.has("chartPreviousClose") ? m.path("chartPreviousClose").asDouble() : m.path("previousClose").asDouble();
    JsonNode opens = r.path("indicators").path("quote").path(0).path("open");
    double open = ltp;
    for (JsonNode o : opens) {
      if (!o.isNull()) {
        open = Math.round(o.asDouble() * 100.0) / 100.0;
        break;
      }
    }
    return new Quote(ins.key(), ltp, prev, open,
        m.path("regularMarketDayHigh").asDouble(ltp), m.path("regularMarketDayLow").asDouble(ltp),
        m.path("regularMarketVolume").asLong(0), 0, System.currentTimeMillis(), "yahoo");
  }

  private Quote fromUpstox(Instrument ins) throws Exception {
    String key = URLEncoder.encode(ins.key(), StandardCharsets.UTF_8).replace("+", "%20");
    JsonNode candles = http.getJson(UPSTOX + "/intraday/" + key + "/minutes/1").path("data").path("candles");
    double[] day = prevSession(ins);
    double prev = day[0];
    if (!candles.isArray() || candles.isEmpty()) {
      // Before the open: show the last session's close, volume and open interest.
      if (prev <= 0) return null;
      return new Quote(ins.key(), prev, prev, prev, prev, prev, (long) day[1], (long) day[2], System.currentTimeMillis(), "upstox");
    }
    // Upstox returns the newest candle first: [time, open, high, low, close, volume, oi].
    JsonNode last = candles.get(0);
    double high = Double.MIN_VALUE, low = Double.MAX_VALUE;
    long vol = 0;
    for (JsonNode c : candles) {
      high = Math.max(high, c.get(2).asDouble());
      low = Math.min(low, c.get(3).asDouble());
      vol += c.get(5).asLong();
    }
    double open = candles.get(candles.size() - 1).get(1).asDouble();
    return new Quote(ins.key(), last.get(4).asDouble(), prev > 0 ? prev : open, open, high, low, vol,
        last.size() > 6 ? last.get(6).asLong() : 0, System.currentTimeMillis(), "upstox");
  }

  /** Previous trading day's close, volume and OI from Upstox daily candles, cached for the day. */
  private double[] prevSession(Instrument ins) {
    LocalDate today = hours.today();
    if (!today.equals(prevCloseDay)) {
      prevCloses.clear();
      prevCloseDay = today;
    }
    return prevCloses.computeIfAbsent(ins.key(), k -> {
      try {
        String key = URLEncoder.encode(k, StandardCharsets.UTF_8).replace("+", "%20");
        JsonNode candles = http.getJson(UPSTOX + "/" + key + "/days/1/" + today + "/" + today.minusDays(12))
            .path("data").path("candles");
        for (JsonNode c : candles) {
          if (!c.get(0).asText().startsWith(today.toString())) {
            return new double[] {c.get(4).asDouble(), c.get(5).asDouble(), c.size() > 6 ? c.get(6).asDouble() : 0};
          }
        }
      } catch (Exception e) {
        log.debug("No previous close for {}: {}", k, e.getMessage());
      }
      return new double[] {0, 0, 0};
    });
  }
}
