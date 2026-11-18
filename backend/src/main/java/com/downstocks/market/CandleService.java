package com.downstocks.market;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Chart candles from Upstox's public candle API, with Yahoo as a fallback for stocks and indices. */
@Service
public class CandleService {
  private static final Logger log = LoggerFactory.getLogger(CandleService.class);
  private static final String UPSTOX = "https://api.upstox.com/v3/historical-candle";

  /** One candle; t is epoch seconds. */
  public record Candle(long t, double o, double h, double l, double c, long v, long oi) {}

  private record Spec(String unit, int n, int lookbackDays, boolean intraday, String yahooInterval, String yahooRange) {}

  private static final Map<String, Spec> SPECS = Map.of(
      "1m", new Spec("minutes", 1, 4, true, "1m", "5d"),
      "3m", new Spec("minutes", 3, 10, true, "5m", "1mo"),
      "5m", new Spec("minutes", 5, 20, true, "5m", "1mo"),
      "15m", new Spec("minutes", 15, 28, true, "15m", "1mo"),
      "30m", new Spec("minutes", 30, 80, true, "30m", "3mo"),
      "1h", new Spec("hours", 1, 80, true, "60m", "3mo"),
      "1D", new Spec("days", 1, 730, false, "1d", "2y"),
      "1W", new Spec("weeks", 1, 1825, false, "1wk", "5y"));

  private record Cached(List<Candle> candles, long at) {}

  private final Http http;
  private final InstrumentService instruments;
  private final QuoteService quotes;
  private final MarketHours hours;
  private final Map<String, Cached> history = new ConcurrentHashMap<>();
  private final Map<String, Cached> intraday = new ConcurrentHashMap<>();

  public CandleService(Http http, InstrumentService instruments, QuoteService quotes, MarketHours hours) {
    this.http = http;
    this.instruments = instruments;
    this.quotes = quotes;
    this.hours = hours;
  }

  public static boolean supported(String interval) {
    return SPECS.containsKey(interval);
  }

  public List<Candle> candles(String key, String interval) {
    Spec spec = SPECS.get(interval);
    if (spec == null) throw new IllegalArgumentException("Unknown interval " + interval);
    Instrument ins = instruments.get(key);
    if (ins == null) throw new IllegalArgumentException("Unknown instrument " + key);
    TreeMap<Long, Candle> merged = new TreeMap<>();
    try {
      for (Candle c : historical(ins, interval, spec)) merged.put(c.t(), c);
      if (spec.intraday()) {
        for (Candle c : today(ins, interval, spec)) merged.put(c.t(), c);
      } else {
        addTodayFromQuote(ins, spec, merged);
      }
    } catch (Exception e) {
      log.debug("Upstox candles failed for {} {}: {}", key, interval, e.getMessage());
    }
    boolean sameInterval = !"3m".equals(interval);
    if (ins.yahooSymbol() != null && (merged.isEmpty() || sameInterval)) {
      // Upstox's history can lag a day behind; Yahoo fills the missing recent sessions.
      long lastHistorical = merged.isEmpty() ? 0 : merged.firstKey();
      for (Candle c : merged.values()) {
        if (c.t() < hours.today().atStartOfDay(MarketHours.IST).toEpochSecond()) lastHistorical = c.t();
      }
      try {
        for (Candle c : yahooRecent(ins, spec, merged.isEmpty())) {
          if (merged.isEmpty() || (c.t() > lastHistorical && !merged.containsKey(c.t()))) merged.put(c.t(), c);
        }
      } catch (Exception e) {
        log.debug("Yahoo candles failed for {}: {}", key, e.getMessage());
      }
    }
    return new ArrayList<>(merged.values());
  }

  private List<Candle> historical(Instrument ins, String interval, Spec spec) throws Exception {
    String cacheKey = ins.key() + "|" + interval;
    Cached c = history.get(cacheKey);
    if (c != null && System.currentTimeMillis() - c.at() < 10 * 60_000) return c.candles();
    LocalDate to = hours.today().minusDays(1);
    LocalDate from = hours.today().minusDays(spec.lookbackDays());
    String url = UPSTOX + "/" + enc(ins.key()) + "/" + spec.unit() + "/" + spec.n() + "/" + to + "/" + from;
    List<Candle> list = parse(http.getJson(url));
    history.put(cacheKey, new Cached(list, System.currentTimeMillis()));
    return list;
  }

  private List<Candle> today(Instrument ins, String interval, Spec spec) throws Exception {
    String cacheKey = ins.key() + "|" + interval;
    Cached c = intraday.get(cacheKey);
    long ttl = hours.isOpen() ? 5_000 : 120_000;
    if (c != null && System.currentTimeMillis() - c.at() < ttl) return c.candles();
    String url = UPSTOX + "/intraday/" + enc(ins.key()) + "/" + spec.unit() + "/" + spec.n();
    List<Candle> list = parse(http.getJson(url));
    intraday.put(cacheKey, new Cached(list, System.currentTimeMillis()));
    return list;
  }

  /** Daily and weekly charts get today's bar from the live quote. */
  private void addTodayFromQuote(Instrument ins, Spec spec, TreeMap<Long, Candle> merged) {
    if (!"days".equals(spec.unit()) || !hours.isTradingDay(hours.today())) return;
    Quote q = quotes.peek(ins.key());
    if (q == null || q.ltp() <= 0 || hours.now().toLocalTime().isBefore(MarketHours.OPEN)) return;
    long t = hours.today().atStartOfDay(MarketHours.IST).toEpochSecond();
    if (merged.containsKey(t)) return;
    merged.put(t, new Candle(t, q.open(), q.high(), q.low(), q.ltp(), q.volume(), q.oi()));
  }

  private static List<Candle> parse(JsonNode body) {
    List<Candle> list = new ArrayList<>();
    for (JsonNode c : body.path("data").path("candles")) {
      long t = OffsetDateTime.parse(c.get(0).asText()).toEpochSecond();
      list.add(new Candle(t, c.get(1).asDouble(), c.get(2).asDouble(), c.get(3).asDouble(), c.get(4).asDouble(),
          c.get(5).asLong(), c.size() > 6 ? c.get(6).asLong() : 0));
    }
    list.sort(Comparator.comparingLong(Candle::t));
    return list;
  }

  private final Map<String, Cached> yahooCache = new ConcurrentHashMap<>();

  /** Recent Yahoo candles (5 days, or the full range when Upstox gave nothing), cached briefly. */
  private List<Candle> yahooRecent(Instrument ins, Spec spec, boolean full) throws Exception {
    String range = full ? spec.yahooRange() : "days".equals(spec.unit()) || "weeks".equals(spec.unit()) ? "1mo" : "5d";
    String cacheKey = ins.key() + "|" + spec.yahooInterval() + "|" + range;
    Cached c = yahooCache.get(cacheKey);
    if (c != null && System.currentTimeMillis() - c.at() < 60_000) return c.candles();
    List<Candle> list = yahoo(ins, spec.yahooInterval(), range);
    yahooCache.put(cacheKey, new Cached(list, System.currentTimeMillis()));
    return list;
  }

  private List<Candle> yahoo(Instrument ins, String interval, String range) throws Exception {
    String url = "https://query1.finance.yahoo.com/v8/finance/chart/" + enc(ins.yahooSymbol())
        + "?interval=" + interval + "&range=" + range;
    JsonNode r = http.getJson(url).path("chart").path("result").path(0);
    JsonNode ts = r.path("timestamp");
    JsonNode q = r.path("indicators").path("quote").path(0);
    boolean daily = interval.equals("1d") || interval.equals("1wk");
    List<Candle> list = new ArrayList<>();
    for (int i = 0; i < ts.size(); i++) {
      if (q.path("close").path(i).isNull()) continue;
      long t = ts.get(i).asLong();
      // Upstox stamps daily bars at midnight IST; Yahoo at the open. Align them so days do not repeat.
      if (daily) t = java.time.Instant.ofEpochSecond(t).atZone(MarketHours.IST).toLocalDate().atStartOfDay(MarketHours.IST).toEpochSecond();
      list.add(new Candle(t, q.path("open").path(i).asDouble(), q.path("high").path(i).asDouble(),
          q.path("low").path(i).asDouble(), q.path("close").path(i).asDouble(), q.path("volume").path(i).asLong(), 0));
    }
    return list;
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
  }
}
