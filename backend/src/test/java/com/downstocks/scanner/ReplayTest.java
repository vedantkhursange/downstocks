package com.downstocks.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Replays the auto-trader's rules candle by candle over the last few sessions of real 5-minute data.
 * Needs the network, so it only runs with -Dreplay=true.
 */
@EnabledIfSystemProperty(named = "replay", matches = "true")
class ReplayTest {
  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  record Result(String day, String symbol, String entryTime, double entry, double stop, double target, String exitTime,
      double exit, String how, double r) {}

  @Test
  void replayRecentSessions() throws Exception {
    List<String> universe;
    try (var in = new BufferedReader(new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream("/universe.txt")), StandardCharsets.UTF_8))) {
      universe = in.lines().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
    HttpClient http = HttpClient.newHttpClient();
    ObjectMapper json = new ObjectMapper();
    List<Result> results = new ArrayList<>();
    int flagsSeen = 0;
    for (String sym : universe) {
      JsonNode r;
      try {
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://query1.finance.yahoo.com/v8/finance/chart/"
            + java.net.URLEncoder.encode(sym + ".NS", StandardCharsets.UTF_8) + "?interval=5m&range=6d"))
            .header("User-Agent", "Mozilla/5.0 DownStocks-replay").build();
        r = json.readTree(http.send(req, HttpResponse.BodyHandlers.ofString()).body()).path("chart").path("result").path(0);
      } catch (Exception e) {
        continue;
      }
      JsonNode ts = r.path("timestamp");
      JsonNode q = r.path("indicators").path("quote").path(0);
      Map<String, List<ScanService.Bar>> days = new LinkedHashMap<>();
      for (int i = 0; i < ts.size(); i++) {
        if (q.path("close").path(i).isNull() || q.path("volume").path(i).asLong() <= 0) continue;
        LocalDateTime t = LocalDateTime.ofInstant(Instant.ofEpochSecond(ts.get(i).asLong()), IST);
        days.computeIfAbsent(t.toLocalDate().toString(), k -> new ArrayList<>()).add(new ScanService.Bar(ts.get(i).asLong(), t.toString(),
            q.path("open").path(i).asDouble(), q.path("high").path(i).asDouble(), q.path("low").path(i).asDouble(),
            q.path("close").path(i).asDouble(), q.path("volume").path(i).asLong()));
      }
      for (Map.Entry<String, List<ScanService.Bar>> d : days.entrySet()) {
        List<ScanService.Bar> bars = d.getValue();
        if (bars.size() < 60) continue; // skip today's partial session
        ScanService.Flag watch = null;
        for (int i = 8; i < bars.size() - 1; i++) {
          LocalTime t = LocalTime.parse(bars.get(i + 1).time().substring(11, 16));
          if (t.isAfter(LocalTime.of(14, 30))) break;
          List<ScanService.Bar> upto = bars.subList(0, i + 1);
          double[] vw = vwap(upto);
          double hi = upto.stream().mapToDouble(ScanService.Bar::h).max().orElseThrow();
          ScanService.Bar last = upto.get(upto.size() - 1);
          if (last.c() > vw[vw.length - 1]) {
            ScanService.Flag f = ScanService.findFlag(upto, vw, hi, 0.05);
            if (f != null) {
              if (watch == null) flagsSeen++;
              watch = f;
            }
          }
          if (watch == null || t.isBefore(LocalTime.of(9, 45))) continue;
          ScanService.Bar next = bars.get(i + 1);
          if (next.c() < watch.boxLow()) {
            watch = null;
            continue;
          }
          if (next.c() > watch.breakout() && next.v() >= watch.triggerVolume()) {
            double noChase = watch.breakout() + 0.3 * (watch.entry() - watch.stop());
            if (next.c() > noChase) {
              watch = null;
              continue;
            }
            double entry = next.c();
            double risk = entry - watch.stop();
            double target = entry + 1.5 * risk;
            String how = "15:20";
            double exit = entry;
            String exitTime = "";
            for (int j = i + 2; j < bars.size(); j++) {
              ScanService.Bar b = bars.get(j);
              exitTime = b.time().substring(11, 16);
              if (b.l() <= watch.stop()) {
                exit = watch.stop();
                how = "stop";
                break;
              }
              if (b.h() >= target) {
                exit = target;
                how = "target";
                break;
              }
              exit = b.c();
              if (exitTime.compareTo("15:20") >= 0) break;
            }
            results.add(new Result(d.getKey(), sym, next.time().substring(11, 16), entry, watch.stop(), target, exitTime, exit, how,
                (exit - entry) / risk));
            break; // one trade per stock per day
          }
        }
      }
    }
    // The bot takes only the first trigger of the day across all stocks.
    Map<String, Result> firstPerDay = new LinkedHashMap<>();
    results.stream().sorted((a, b) -> (a.day() + a.entryTime()).compareTo(b.day() + b.entryTime()))
        .forEach(x -> firstPerDay.putIfAbsent(x.day(), x));
    System.out.println("\n=== Replay: " + flagsSeen + " flags seen, " + results.size() + " triggers across all stocks ===");
    double sumR = 0;
    int wins = 0;
    for (Result x : results) {
      sumR += x.r();
      if (x.r() > 0) wins++;
      System.out.printf("%s %-11s in %s @ %.2f stop %.2f tgt %.2f -> %s %s @ %.2f  R=%.2f%n", x.day(), x.symbol(), x.entryTime(),
          x.entry(), x.stop(), x.target(), x.how(), x.exitTime(), x.exit(), x.r());
    }
    if (!results.isEmpty()) System.out.printf("All triggers: win rate %.0f%%, average R %.2f%n", wins * 100.0 / results.size(), sumR / results.size());
    System.out.println("--- First trigger each day (what the bot with 1 trade/day would take) ---");
    for (Result x : firstPerDay.values()) {
      System.out.printf("%s %-11s in %s -> %s, R=%.2f%n", x.day(), x.symbol(), x.entryTime(), x.how(), x.r());
    }
  }

  private static double[] vwap(List<ScanService.Bar> bars) {
    double pv = 0, vv = 0;
    double[] out = new double[bars.size()];
    for (int i = 0; i < bars.size(); i++) {
      ScanService.Bar b = bars.get(i);
      pv += (b.h() + b.l() + b.c()) / 3 * b.v();
      vv += b.v();
      out[i] = pv / vv;
    }
    return out;
  }
}
