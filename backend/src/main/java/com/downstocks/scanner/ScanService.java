package com.downstocks.scanner;

import com.downstocks.market.Http;
import com.downstocks.market.Instrument;
import com.downstocks.market.InstrumentService;
import com.downstocks.market.MarketHours;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.stereotype.Service;

/**
 * Intraday scanner: relative volume, trend versus VWAP, key levels, and a flag detector that finds a
 * strong push followed by a quiet rest box (the setup used in practice).
 */
@Service
public class ScanService {
  public record Bar(long t, String time, double o, double h, double l, double c, long v) {}

  /** A push followed by a tight, quiet box. Prices are suggestions for the plan, not advice. */
  public record Flag(
      String boxStart, int boxBars, double boxHigh, double boxLow, double breakout, double stop, double entry,
      double target, double pushPct, double volumeRatio, long quietVolume, long triggerVolume, int qtyFor500) {}

  public record Row(
      String symbol, String instrumentKey, double last, double changePct, double relVolume, double turnoverCr,
      double vsVwapPct, int trendBars, double vwap, double orHigh, double orLow, double prevHigh, double prevLow,
      double dayHigh, double dayLow, double rangePos, String time, Flag flag, List<Bar> recent) {}

  public record Result(long scannedAt, String session, int count, List<Row> rows, List<String> errors) {}

  private final Http http;
  private final InstrumentService instruments;
  private final MarketHours hours;
  private final List<String> universe;
  private final ExecutorService pool = Executors.newFixedThreadPool(6);
  private volatile Result last;

  public ScanService(Http http, InstrumentService instruments, MarketHours hours) throws Exception {
    this.http = http;
    this.instruments = instruments;
    this.hours = hours;
    try (var in = new BufferedReader(new InputStreamReader(
        Objects.requireNonNull(getClass().getResourceAsStream("/universe.txt")), StandardCharsets.UTF_8))) {
      universe = in.lines().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
  }

  public synchronized Result scan(boolean force, List<String> symbols) {
    boolean custom = symbols != null && !symbols.isEmpty();
    if (!custom && !force && last != null && System.currentTimeMillis() - last.scannedAt() < 60_000) return last;
    List<String> list = custom ? new ArrayList<>(new LinkedHashSet<>(symbols)) : universe;
    List<String> errors = java.util.Collections.synchronizedList(new ArrayList<>());
    List<CompletableFuture<Row>> jobs = list.stream()
        .map(s -> CompletableFuture.supplyAsync(() -> {
          try {
            return one(s);
          } catch (Exception e) {
            errors.add(s + ": " + e.getMessage());
            return null;
          }
        }, pool))
        .toList();
    List<Row> rows = jobs.stream().map(CompletableFuture::join).filter(Objects::nonNull)
        .sorted(Comparator.comparingDouble(Row::relVolume).reversed()).toList();
    Result r = new Result(System.currentTimeMillis(), hours.status(), rows.size(), rows, errors);
    if (!custom) last = r;
    return r;
  }

  private Row one(String symbol) throws Exception {
    String yahoo = URLEncoder.encode(symbol + ".NS", StandardCharsets.UTF_8);
    JsonNode res = http.getJson("https://query1.finance.yahoo.com/v8/finance/chart/" + yahoo + "?interval=5m&range=6d")
        .path("chart").path("result").path(0);
    JsonNode ts = res.path("timestamp");
    JsonNode q = res.path("indicators").path("quote").path(0);
    List<Bar> bars = new ArrayList<>();
    for (int i = 0; i < ts.size(); i++) {
      if (q.path("close").path(i).isNull() || q.path("volume").path(i).asLong() <= 0) continue;
      long t = ts.get(i).asLong();
      LocalDateTime ist = LocalDateTime.ofInstant(Instant.ofEpochSecond(t), MarketHours.IST);
      bars.add(new Bar(t, ist.toString(), r2(q.path("open").path(i).asDouble()), r2(q.path("high").path(i).asDouble()),
          r2(q.path("low").path(i).asDouble()), r2(q.path("close").path(i).asDouble()), q.path("volume").path(i).asLong()));
    }
    if (bars.isEmpty()) throw new IllegalStateException("no candles");
    List<LocalDate> days = bars.stream().map(b -> LocalDate.parse(b.time().substring(0, 10))).distinct().toList();
    LocalDate today = days.get(days.size() - 1);
    List<Bar> tb = bars.stream().filter(b -> b.time().startsWith(today.toString())).toList();
    String now = tb.get(tb.size() - 1).time().substring(11, 16);

    double vol = tb.stream().mapToLong(Bar::v).sum();
    List<LocalDate> pastDays = days.subList(Math.max(0, days.size() - 5), days.size() - 1);
    double pastAvg = pastDays.stream()
        .mapToDouble(d -> bars.stream().filter(b -> b.time().startsWith(d.toString()) && b.time().substring(11, 16).compareTo(now) <= 0)
            .mapToLong(Bar::v).sum())
        .average().orElse(0);
    double rVol = pastAvg > 0 ? vol / pastAvg : 0;

    double pv = 0, vv = 0;
    double[] vw = new double[tb.size()];
    for (int i = 0; i < tb.size(); i++) {
      Bar b = tb.get(i);
      pv += (b.h() + b.l() + b.c()) / 3 * b.v();
      vv += b.v();
      vw[i] = pv / vv;
    }
    double lastPx = tb.get(tb.size() - 1).c();
    double vwap = vw[vw.length - 1];
    LocalDate prevDay = days.size() > 1 ? days.get(days.size() - 2) : today;
    List<Bar> prev = bars.stream().filter(b -> b.time().startsWith(prevDay.toString())).toList();
    double prevClose = prev.isEmpty() ? tb.get(0).o() : prev.get(prev.size() - 1).c();
    int side = lastPx >= vwap ? 1 : -1;
    int n = Math.min(12, tb.size());
    int trend = 0;
    for (int i = tb.size() - n; i < tb.size(); i++) if ((tb.get(i).c() - vw[i]) * side > 0) trend++;
    List<Bar> or = tb.stream().filter(b -> b.time().substring(11, 16).compareTo("09:30") < 0).toList();
    double hi = tb.stream().mapToDouble(Bar::h).max().orElse(lastPx);
    double lo = tb.stream().mapToDouble(Bar::l).min().orElse(lastPx);
    double turnover = tb.stream().mapToDouble(b -> b.c() * b.v()).sum() / 1e7;
    Instrument ins = instruments.equity(symbol);
    double tick = ins == null ? 0.05 : ins.tick();
    Flag flag = side > 0 ? findFlag(tb, vw, hi, tick) : null;

    return new Row(symbol, ins == null ? null : ins.key(), lastPx, r2((lastPx / prevClose - 1) * 100), r2(rVol),
        Math.round(turnover), r2((lastPx / vwap - 1) * 100), trend, r2(vwap),
        or.stream().mapToDouble(Bar::h).max().orElse(0), or.stream().mapToDouble(Bar::l).min().orElse(0),
        prev.stream().mapToDouble(Bar::h).max().orElse(0), prev.stream().mapToDouble(Bar::l).min().orElse(0),
        hi, lo, hi > lo ? r2((lastPx - lo) / (hi - lo)) : 0, now, flag,
        tb.subList(Math.max(0, tb.size() - 24), tb.size()));
  }

  /**
   * Looks back from the latest bar for the longest quiet box (range at most 0.8% of price, 4 to 24
   * bars), preceded by a push of at least 0.6% on heavier volume, all above VWAP.
   */
  static Flag findFlag(List<Bar> tb, double[] vw, double dayHigh, double tick) {
    int end = tb.size() - 1;
    if (end < 8) return null;
    int bestStart = -1;
    double boxHigh = 0, boxLow = 0;
    double h = Double.MIN_VALUE, l = Double.MAX_VALUE;
    long boxVolSoFar = 0;
    for (int s = end; s >= Math.max(1, end - 23); s--) {
      int count = end - s;
      // A volume spike marks the push; it belongs before the box, not inside it.
      if (count >= 3 && tb.get(s).v() > 1.6 * boxVolSoFar / count) break;
      h = Math.max(h, tb.get(s).h());
      l = Math.min(l, tb.get(s).l());
      if ((h - l) / tb.get(end).c() > 0.008) break;
      boxVolSoFar += tb.get(s).v();
      if (end - s + 1 >= 4) {
        bestStart = s;
        boxHigh = h;
        boxLow = l;
      }
    }
    if (bestStart < 0) return null;
    int pushEnd = bestStart - 1;
    int pushStart = Math.max(0, pushEnd - 5);
    double pushLow = Double.MAX_VALUE, pushHigh = 0;
    long pushVol = 0;
    for (int i = pushStart; i <= pushEnd; i++) {
      pushLow = Math.min(pushLow, tb.get(i).l());
      pushHigh = Math.max(pushHigh, tb.get(i).h());
      pushVol += tb.get(i).v();
    }
    double pushPct = (pushHigh - pushLow) / pushLow * 100;
    double pushAvg = (double) pushVol / (pushEnd - pushStart + 1);
    long boxVol = 0;
    for (int i = bestStart; i <= end; i++) boxVol += tb.get(i).v();
    long quiet = boxVol / (end - bestStart + 1);
    double ratio = quiet > 0 ? pushAvg / quiet : 0;
    boolean aboveVwap = boxLow > vw[bestStart];
    boolean pushUp = tb.get(pushEnd).c() > tb.get(pushStart).o();
    if (pushPct < 0.6 || ratio < 1.3 || !aboveVwap || !pushUp) return null;

    // If the day's high sits just above the box, the breakout has to clear it too.
    double breakout = dayHigh > boxHigh && (dayHigh - boxHigh) / boxHigh < 0.004 ? dayHigh : boxHigh;
    double stop = tickRound(boxLow - tick, tick);
    double entry = tickRound(breakout + tick, tick);
    double risk = entry - stop;
    if (risk <= 0) return null;
    double target = tickRound(entry + 1.5 * risk, tick);
    int qty = (int) Math.max(1, Math.floor(500 / risk));
    return new Flag(tb.get(bestStart).time().substring(11, 16), end - bestStart + 1, r2(boxHigh), r2(boxLow), r2(breakout), stop,
        entry, target, r2(pushPct), r2(ratio), quiet, quiet * 2, qty);
  }

  private static double tickRound(double p, double tick) {
    return Math.round(Math.round(p / tick) * tick * 100.0) / 100.0;
  }

  private static double r2(double v) {
    return Math.round(v * 100.0) / 100.0;
  }

  @SuppressWarnings("unused")
  private static long epoch(LocalDateTime t) {
    return t.toEpochSecond(ZoneOffset.ofHoursMinutes(5, 30));
  }
}
