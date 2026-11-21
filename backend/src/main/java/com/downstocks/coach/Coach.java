package com.downstocks.coach;

import com.downstocks.trading.OrderStatus;
import com.downstocks.trading.PaperOrder;
import com.downstocks.trading.Side;
import com.downstocks.trading.Trade;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The Trade Coach: rule-based review of a user's practice trades. No AI service and no tips about what
 * to buy. It rebuilds complete trades from fills, checks each against common risk-management and
 * discipline rules, and turns the patterns it finds into plain-language lessons.
 *
 * Pure logic (no database), so it is easy to test.
 */
public final class Coach {
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  /** One complete trade: from flat to a position and back to flat. */
  public static final class Trip {
    public String symbol;
    public String instrumentKey;
    public String product;
    public String direction; // LONG or SHORT
    public Instant entryTime;
    public Instant exitTime;
    public LocalDate date;
    public int maxQty;
    public double avgEntry;
    public double avgExit;
    public double gross;
    public double charges;
    public double net;
    public long holdMinutes;
    public double positionValue;
    public double capitalPct;
    public boolean stopUsed;
    public double stopPrice;
    public Double rMultiple;
    public boolean autoSquaredOff;
    public int score;
    public final List<Flag> flags = new ArrayList<>();

    // working state while the trip is open
    transient int signedQty;
    transient double entryCost;
    transient int entryQty;
    transient double exitValue;
    transient int exitQty;
  }

  public record Flag(String code, String severity, String title, String detail) {}

  public record Lesson(String code, int count, String title, String why, String doNext) {}

  public record Bucket(String label, int trades, int wins, double net) {}

  public record Point(long time, double value) {}

  public record Report(
      int trades, int wins, int losses, double winRate, double net, double charges, double avgWin, double avgLoss,
      double profitFactor, double expectancy, double maxDrawdown, double bestTrade, double worstTrade,
      double avgHoldWinMin, double avgHoldLossMin, int stopUsedPct, int score, String grade,
      Map<String, Integer> categoryScores, List<Point> equity, List<Map<String, Object>> daily,
      List<Bucket> byHour, List<Bucket> byWeekday, List<Bucket> bySymbol, List<Bucket> byProduct,
      List<Lesson> lessons, List<Trip> recent, int openPositions) {}

  private Coach() {}

  /** Rebuilds complete trades from fills, oldest first. Positions still open are counted, not reviewed. */
  public static List<Trip> trips(List<Trade> fills, List<PaperOrder> stopOrders, double startingCapital) {
    List<Trade> sorted = new ArrayList<>(fills);
    sorted.sort(Comparator.comparing((Trade t) -> t.time).thenComparing(t -> t.id == null ? 0 : t.id));
    Map<String, Trip> open = new HashMap<>();
    List<Trip> done = new ArrayList<>();
    double capital = startingCapital;
    List<Trade> queue = new ArrayList<>(sorted);
    for (int idx = 0; idx < queue.size(); idx++) {
      Trade t = queue.get(idx);
      String key = t.instrumentKey + "|" + t.product;
      int signed = t.side == Side.BUY ? t.qty : -t.qty;
      Trip current = open.get(key);
      if (current != null && current.signedQty != 0 && Integer.signum(signed) != Integer.signum(current.signedQty)
          && Math.abs(signed) > Math.abs(current.signedQty)) {
        // One order closed the position and opened the other way: split it into two fills.
        int closeQty = Math.abs(current.signedQty);
        Trade rest = new Trade();
        rest.id = t.id;
        rest.time = t.time;
        rest.tradeDate = t.tradeDate;
        rest.instrumentKey = t.instrumentKey;
        rest.symbol = t.symbol;
        rest.product = t.product;
        rest.side = t.side;
        rest.qty = t.qty - closeQty;
        rest.price = t.price;
        rest.charges = t.charges * rest.qty / t.qty;
        rest.tag = t.tag;
        Trade closing = new Trade();
        closing.id = t.id;
        closing.time = t.time;
        closing.tradeDate = t.tradeDate;
        closing.instrumentKey = t.instrumentKey;
        closing.symbol = t.symbol;
        closing.product = t.product;
        closing.side = t.side;
        closing.qty = closeQty;
        closing.price = t.price;
        closing.charges = t.charges - rest.charges;
        closing.realisedPnl = t.realisedPnl;
        closing.tag = t.tag;
        queue.set(idx, closing);
        queue.add(idx + 1, rest);
        t = closing;
        signed = t.side == Side.BUY ? t.qty : -t.qty;
      }
      Trip trip = open.get(key);
      if (trip == null) {
        trip = new Trip();
        trip.symbol = t.symbol;
        trip.instrumentKey = t.instrumentKey;
        trip.product = t.product == null ? "" : t.product.name();
        trip.direction = signed > 0 ? "LONG" : "SHORT";
        trip.entryTime = t.time;
        trip.date = t.tradeDate;
        open.put(key, trip);
      }
      boolean adds = Integer.signum(signed) == Integer.signum(trip.signedQty) || trip.signedQty == 0;
      if (adds) {
        trip.entryCost += t.price * t.qty;
        trip.entryQty += t.qty;
      } else {
        trip.exitValue += t.price * t.qty;
        trip.exitQty += t.qty;
      }
      trip.signedQty += signed;
      trip.maxQty = Math.max(trip.maxQty, Math.abs(trip.signedQty));
      trip.gross += t.realisedPnl;
      trip.charges += t.charges;
      if ("SQUAREOFF".equals(t.tag)) trip.autoSquaredOff = true;
      if (trip.signedQty == 0) {
        trip.exitTime = t.time;
        trip.avgEntry = trip.entryQty > 0 ? trip.entryCost / trip.entryQty : 0;
        trip.avgExit = trip.exitQty > 0 ? trip.exitValue / trip.exitQty : 0;
        trip.net = round(trip.gross - trip.charges);
        trip.gross = round(trip.gross);
        trip.charges = round(trip.charges);
        trip.holdMinutes = Math.max(0, Duration.between(trip.entryTime, trip.exitTime).toMinutes());
        trip.positionValue = round(trip.avgEntry * trip.maxQty);
        trip.capitalPct = capital > 0 ? round(trip.positionValue / capital * 100) : 0;
        markStop(trip, stopOrders);
        capital += trip.net;
        open.remove(key);
        done.add(trip);
      }
    }
    return done;
  }

  /** A trade was protected if a stop order on the exit side existed while it was open. */
  static void markStop(Trip trip, List<PaperOrder> stops) {
    Side exitSide = "LONG".equals(trip.direction) ? Side.SELL : Side.BUY;
    for (PaperOrder o : stops) {
      if (!trip.instrumentKey.equals(o.instrumentKey) || o.side != exitSide) continue;
      if (o.createdAt == null || o.createdAt.isAfter(trip.exitTime)) continue;
      Instant ended = o.status == OrderStatus.OPEN || o.status == OrderStatus.TRIGGER_PENDING ? null : o.updatedAt;
      if (ended != null && ended.isBefore(trip.entryTime)) continue;
      trip.stopUsed = true;
      trip.stopPrice = o.triggerPrice > 0 ? o.triggerPrice : o.price;
    }
    if (trip.stopUsed && trip.stopPrice > 0 && trip.avgEntry > 0) {
      double risk = Math.abs(trip.avgEntry - trip.stopPrice) * trip.maxQty;
      if (risk > 0) trip.rMultiple = round(trip.gross / risk);
    }
  }

  /** Checks every trade against the rules and builds the full report. */
  public static Report review(List<Trip> trips, double startingCapital, int openPositions) {
    Trip prev = null;
    Map<LocalDate, Integer> perDay = new HashMap<>();
    for (Trip t : trips) perDay.merge(t.date, 1, Integer::sum);
    for (Trip t : trips) {
      check(t, prev, perDay.getOrDefault(t.date, 0), startingCapital);
      prev = t;
    }

    int n = trips.size();
    int wins = 0, losses = 0, stopped = 0;
    double net = 0, charges = 0, winSum = 0, lossSum = 0, best = 0, worst = 0, peak = 0, dd = 0, eq = 0;
    double holdWin = 0, holdLoss = 0;
    List<Point> equity = new ArrayList<>();
    Map<String, double[]> daily = new TreeMap<>();
    Map<Integer, double[]> hour = new TreeMap<>();
    Map<Integer, double[]> weekday = new TreeMap<>();
    Map<String, double[]> symbol = new LinkedHashMap<>();
    Map<String, double[]> product = new LinkedHashMap<>();
    for (Trip t : trips) {
      boolean win = t.net > 0;
      if (win) {
        wins++;
        winSum += t.net;
        holdWin += t.holdMinutes;
      } else {
        losses++;
        lossSum += t.net;
        holdLoss += t.holdMinutes;
      }
      if (t.stopUsed) stopped++;
      net += t.net;
      charges += t.charges;
      best = Math.max(best, t.net);
      worst = Math.min(worst, t.net);
      eq += t.net;
      peak = Math.max(peak, eq);
      dd = Math.max(dd, peak - eq);
      equity.add(new Point(t.exitTime.getEpochSecond(), round(eq)));
      add(daily, t.date.toString(), t);
      var local = t.entryTime.atZone(IST);
      add(hour, local.getHour(), t);
      add(weekday, local.getDayOfWeek().getValue(), t);
      add(symbol, t.symbol, t);
      add(product, t.product, t);
    }
    double avgWin = wins > 0 ? winSum / wins : 0;
    double avgLoss = losses > 0 ? lossSum / losses : 0;
    double profitFactor = lossSum < 0 ? winSum / -lossSum : (winSum > 0 ? 99 : 0);

    // Scores out of 100: risk (stops, size), discipline (rules about behaviour), results (edge).
    int risk = 100, discipline = 100;
    Map<String, Integer> counts = new LinkedHashMap<>();
    for (Trip t : trips) for (Flag f : t.flags) counts.merge(f.code(), 1, Integer::sum);
    if (n > 0) {
      risk -= pct(counts.getOrDefault("NO_STOP", 0), n) * 50 / 100;
      risk -= pct(counts.getOrDefault("BIG_SIZE", 0), n) * 30 / 100;
      risk -= pct(counts.getOrDefault("BIG_LOSS", 0), n) * 20 / 100;
      discipline -= pct(counts.getOrDefault("REVENGE", 0), n) * 40 / 100;
      discipline -= pct(counts.getOrDefault("OVERTRADING", 0), n) * 30 / 100;
      discipline -= pct(counts.getOrDefault("SQUAREOFF", 0), n) * 15 / 100;
      discipline -= pct(counts.getOrDefault("LATE_ENTRY", 0), n) * 15 / 100;
    }
    int results = n == 0 ? 0 : (int) Math.round(Math.min(100, Math.max(0,
        50 + (profitFactor >= 99 ? 50 : (profitFactor - 1) * 40) + (avgLoss < 0 && avgWin > -avgLoss ? 10 : 0))));
    Map<String, Integer> cats = new LinkedHashMap<>();
    cats.put("Risk control", clamp(risk));
    cats.put("Discipline", clamp(discipline));
    cats.put("Results", results);
    // Process matters more than luck while learning: risk and discipline count 40% each.
    int score = n == 0 ? 0 : (int) Math.round(clamp(risk) * 0.4 + clamp(discipline) * 0.4 + results * 0.2);

    List<Lesson> lessons = lessons(counts, n, avgWin, avgLoss, wins > 0 ? holdWin / wins : 0, losses > 0 ? holdLoss / losses : 0);
    List<Trip> recent = new ArrayList<>(trips);
    java.util.Collections.reverse(recent);
    if (recent.size() > 60) recent = recent.subList(0, 60);

    List<Map<String, Object>> dailyOut = new ArrayList<>();
    for (var e : daily.entrySet()) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("date", e.getKey());
      m.put("net", round(e.getValue()[2]));
      m.put("trades", (int) e.getValue()[0]);
      dailyOut.add(m);
    }
    String[] days = {"", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
    List<Bucket> byHour = hour.entrySet().stream().map(e -> bucket(String.format("%02d:00", e.getKey()), e.getValue())).toList();
    List<Bucket> byWeekday = weekday.entrySet().stream().map(e -> bucket(days[e.getKey()], e.getValue())).toList();
    List<Bucket> bySymbol = symbol.entrySet().stream().map(e -> bucket(e.getKey(), e.getValue()))
        .sorted(Comparator.comparingInt(Bucket::trades).reversed()).limit(8).toList();
    List<Bucket> byProduct = product.entrySet().stream().map(e -> bucket(label(e.getKey()), e.getValue())).toList();

    return new Report(n, wins, losses, n > 0 ? round(wins * 100.0 / n) : 0, round(net), round(charges), round(avgWin),
        round(avgLoss), round(Math.min(profitFactor, 99)), n > 0 ? round(net / n) : 0, round(dd), round(best), round(worst),
        wins > 0 ? Math.round(holdWin / wins) : 0, losses > 0 ? Math.round(holdLoss / losses) : 0,
        n > 0 ? (int) Math.round(stopped * 100.0 / n) : 0, score, grade(score, n), cats, equity, dailyOut,
        byHour, byWeekday, bySymbol, byProduct, lessons, recent, openPositions);
  }

  static void check(Trip t, Trip prev, int tradesThatDay, double startingCapital) {
    int score = 100;
    if (!t.stopUsed) {
      score -= 30;
      t.flags.add(new Flag("NO_STOP", "high", "No stop-loss",
          "Nothing would have limited the loss if the price moved against you."));
    }
    boolean intraday = "MIS".equals(t.product);
    if (t.capitalPct > (intraday ? 200 : 60)) {
      score -= 20;
      t.flags.add(new Flag("BIG_SIZE", "high", "Very large position",
          String.format("This position was worth %.0f%% of your capital. One bad move can wipe out weeks of gains.", t.capitalPct)));
    }
    if (t.net < 0 && -t.net > startingCapital * 0.02) {
      score -= 15;
      t.flags.add(new Flag("BIG_LOSS", "high", "Loss over 2% of capital",
          String.format("You lost %.0f, more than 2%% of your capital in one trade.", -t.net)));
    }
    if (t.rMultiple != null && t.rMultiple < -1.2) {
      score -= 10;
      t.flags.add(new Flag("LOSS_BEYOND_STOP", "medium", "Lost more than planned",
          String.format("You lost %.1f× your planned risk. The stop was moved, ignored or gapped through.", -t.rMultiple)));
    }
    if (prev != null && prev.net < 0 && prev.exitTime != null
        && Duration.between(prev.exitTime, t.entryTime).toMinutes() <= 10 && t.positionValue >= prev.positionValue) {
      score -= 20;
      t.flags.add(new Flag("REVENGE", "high", "Possible revenge trade",
          "You entered again within 10 minutes of a loss, with the same or bigger size."));
    }
    if (tradesThatDay > 10) {
      score -= 10;
      t.flags.add(new Flag("OVERTRADING", "medium", "Over-trading day",
          "You made " + tradesThatDay + " trades that day. Charges add up and decisions get rushed."));
    }
    if (t.autoSquaredOff) {
      score -= 10;
      t.flags.add(new Flag("SQUAREOFF", "medium", "Closed by auto square-off",
          "Intraday (MIS) positions are closed at 15:20 if you don't exit. Plan your exit before then."));
    }
    LocalTime entry = t.entryTime.atZone(IST).toLocalTime();
    if (intraday && entry.isAfter(LocalTime.of(14, 59))) {
      score -= 5;
      t.flags.add(new Flag("LATE_ENTRY", "low", "Late intraday entry",
          "Entering after 3 PM leaves little time before square-off at 15:20."));
    }
    if (intraday && entry.isBefore(LocalTime.of(9, 20)) && entry.isAfter(LocalTime.of(9, 14))) {
      t.flags.add(new Flag("OPENING_RUSH", "low", "Traded the first 5 minutes",
          "Prices jump around most just after the open. Many traders wait for the first candles to settle."));
    }
    if (t.net > 0 && t.rMultiple != null && t.rMultiple >= 2) {
      t.flags.add(new Flag("GOOD_RR", "good", "Good reward for the risk",
          String.format("You made %.1f× what you risked. This is what a good trade looks like.", t.rMultiple)));
    }
    if (t.stopUsed && t.net < 0 && (t.rMultiple == null || t.rMultiple >= -1.2)) {
      t.flags.add(new Flag("DISCIPLINED_LOSS", "good", "Small, controlled loss",
          "The stop did its job. Small losses like this are part of every good trader's record."));
    }
    t.score = Math.max(0, score);
  }

  static List<Lesson> lessons(Map<String, Integer> counts, int n, double avgWin, double avgLoss, double holdWin, double holdLoss) {
    List<Lesson> out = new ArrayList<>();
    if (n == 0) return out;
    lesson(out, counts, "NO_STOP", "Use a stop-loss on every trade",
        "Trades without a stop-loss turn small mistakes into big losses.",
        "Before you enter, decide the price where you are wrong, and place a stop-loss (SL or SL-M) order there. Bracket orders do this for you.");
    lesson(out, counts, "BIG_SIZE", "Size positions by risk, not by how sure you feel",
        "Very large positions make each mistake expensive.",
        "Try risking at most 1% of your capital per trade: quantity = (1% of capital) ÷ (entry − stop).");
    lesson(out, counts, "REVENGE", "Pause after a loss",
        "Jumping back in right after a loss, often with more size, is called revenge trading. It's driven by emotion, not a plan.",
        "After any loss, wait at least 15 minutes and write in your journal what happened before the next trade.");
    lesson(out, counts, "OVERTRADING", "Fewer, better trades",
        "Many trades a day means more charges and less time to think about each one.",
        "Set a daily limit, for example 3 to 5 trades, and only take setups you wrote down beforehand.");
    lesson(out, counts, "SQUAREOFF", "Plan your exit time",
        "Some of your intraday positions were closed by the 15:20 auto square-off.",
        "Decide your exit before entering: a target, a stop, and a time (for example, out by 3 PM).");
    lesson(out, counts, "LOSS_BEYOND_STOP", "Respect your stop",
        "Some losses were bigger than the risk you planned.",
        "Don't move a stop further away once the trade is on. If the idea was wrong, accept the small loss.");
    lesson(out, counts, "BIG_LOSS", "Protect your capital",
        "Single losses above 2% of capital are hard to recover from.",
        "Keep each trade's possible loss small enough that ten losses in a row would still leave you in the game.");
    if (avgLoss < 0 && avgWin > 0 && -avgLoss > avgWin * 1.3) {
      out.add(new Lesson("SMALL_WINS_BIG_LOSSES", 0, "Your losses are bigger than your wins",
          String.format("Average win %.0f vs average loss %.0f. Even a high win rate struggles with this.", avgWin, -avgLoss),
          "Aim for targets at least 1.5–2× your stop distance, and exit losers at the stop."));
    }
    if (holdWin > 0 && holdLoss > holdWin * 2) {
      out.add(new Lesson("HOLD_LOSERS", 0, "You hold losers longer than winners",
          String.format("Winners lasted about %.0f min, losers about %.0f min. Hoping a loser comes back is a common, costly habit.", holdWin, holdLoss),
          "Let the stop-loss close losing trades automatically, and give winning trades room to reach the target."));
    }
    out.sort(Comparator.comparingInt(Lesson::count).reversed());
    if (out.isEmpty()) {
      out.add(new Lesson("KEEP_GOING", 0, "Good habits so far",
          "No risky patterns found in your recent trades.",
          "Keep using stop-losses, keep sizes small, and write a short plan before each trade in the journal."));
    }
    return out;
  }

  private static void lesson(List<Lesson> out, Map<String, Integer> counts, String code, String title, String why, String next) {
    int c = counts.getOrDefault(code, 0);
    if (c > 0) out.add(new Lesson(code, c, title, why, next));
  }

  static String grade(int score, int n) {
    if (n == 0) return "–";
    return score >= 85 ? "A" : score >= 70 ? "B" : score >= 55 ? "C" : score >= 40 ? "D" : "E";
  }

  private static String label(String product) {
    return switch (product) {
      case "MIS" -> "Intraday (MIS)";
      case "CNC" -> "Delivery (CNC)";
      case "NRML" -> "F&O carry (NRML)";
      default -> product;
    };
  }

  private static <K> void add(Map<K, double[]> m, K key, Trip t) {
    double[] v = m.computeIfAbsent(key, k -> new double[3]);
    v[0]++;
    if (t.net > 0) v[1]++;
    v[2] += t.net;
  }

  private static Bucket bucket(String label, double[] v) {
    return new Bucket(label, (int) v[0], (int) v[1], round(v[2]));
  }

  private static int pct(int count, int n) {
    return (int) Math.round(count * 100.0 / n);
  }

  private static int clamp(int v) {
    return Math.max(0, Math.min(100, v));
  }

  static double round(double v) {
    return Math.round(v * 100.0) / 100.0;
  }
}
