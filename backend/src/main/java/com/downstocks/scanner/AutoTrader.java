package com.downstocks.scanner;

import com.downstocks.journal.JournalEntry;
import com.downstocks.journal.JournalService;
import com.downstocks.market.MarketHours;
import com.downstocks.market.Quote;
import com.downstocks.market.QuoteService;
import com.downstocks.trading.Events;
import com.downstocks.trading.OrderRequest;
import com.downstocks.trading.OrderService;
import com.downstocks.trading.OrderType;
import com.downstocks.trading.PaperOrder;
import com.downstocks.trading.Product;
import com.downstocks.trading.Side;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Paper-trades the flag breakout by the practice rules: find a push + quiet box, wait for a 5-minute
 * candle to CLOSE above the box on at least twice the quiet volume, buy at market only if the price
 * is not past the no-chase level, stop below the box, target 1.5R, risk about ₹500, one trade a day,
 * no entries after 14:30. Exits are the bracket orders, and intraday positions square off at 15:20.
 */
@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "downstocks.auto-trader.enabled", havingValue = "true")
public class AutoTrader {
  private static final Logger log = LoggerFactory.getLogger(AutoTrader.class);
  public static final String SETUP = "Auto: flag breakout";

  public record Settings(boolean enabled, double riskPerTrade, int maxTradesPerDay, String earliest, String cutoff,
      double minRelVolume, double minTurnoverCr) {}

  public record Watch(String symbol, String key, ScanService.Flag flag, String foundAt, String state, String note) {}

  public record LogLine(String time, String text) {}

  public record State(Settings settings, String session, int tradesToday, List<Watch> watching, List<LogLine> log) {}

  private final ScanService scanner;
  private final OrderService orders;
  private final QuoteService quotes;
  private final JournalService.Entries journal;
  private final MarketHours hours;
  private final Events events;
  private final Path settingsFile;
  /** The one account this bot trades for. It is a personal tool, switched off on the public site. */
  private final long ownerId;
  private volatile Settings settings;
  private final Map<String, Watch> watching = new LinkedHashMap<>();
  private final Deque<LogLine> logLines = new ArrayDeque<>();
  private LocalDate day = LocalDate.MIN;
  private long lastFullScan = 0;

  public AutoTrader(ScanService scanner, OrderService orders, QuoteService quotes, JournalService.Entries journal, MarketHours hours,
      Events events, @Value("${DOWNSTOCKS_DATA:../data}") String dataDir,
      @Value("${downstocks.auto-trader.user-id}") long ownerId) {
    this.ownerId = ownerId;
    this.scanner = scanner;
    this.orders = orders;
    this.quotes = quotes;
    this.journal = journal;
    this.hours = hours;
    this.events = events;
    this.settingsFile = Path.of(dataDir).resolve("autotrader.properties");
    this.settings = load();
  }

  private Settings load() {
    Properties p = new Properties();
    try {
      if (Files.exists(settingsFile)) try (var in = Files.newInputStream(settingsFile)) {
        p.load(in);
      }
    } catch (Exception e) {
      log.warn("Could not read {}: {}", settingsFile, e.getMessage());
    }
    return new Settings(
        Boolean.parseBoolean(p.getProperty("enabled", "false")),
        Double.parseDouble(p.getProperty("riskPerTrade", "500")),
        Integer.parseInt(p.getProperty("maxTradesPerDay", "1")),
        p.getProperty("earliest", "09:45"),
        p.getProperty("cutoff", "14:30"),
        Double.parseDouble(p.getProperty("minRelVolume", "1.5")),
        Double.parseDouble(p.getProperty("minTurnoverCr", "50")));
  }

  public synchronized Settings update(Settings s) {
    LocalTime.parse(s.earliest());
    LocalTime.parse(s.cutoff());
    if (s.riskPerTrade() <= 0 || s.maxTradesPerDay() < 0) throw new IllegalArgumentException("Risk and trade count must be positive");
    Properties p = new Properties();
    p.setProperty("enabled", String.valueOf(s.enabled()));
    p.setProperty("riskPerTrade", String.valueOf(s.riskPerTrade()));
    p.setProperty("maxTradesPerDay", String.valueOf(s.maxTradesPerDay()));
    p.setProperty("earliest", s.earliest());
    p.setProperty("cutoff", s.cutoff());
    p.setProperty("minRelVolume", String.valueOf(s.minRelVolume()));
    p.setProperty("minTurnoverCr", String.valueOf(s.minTurnoverCr()));
    try {
      Files.createDirectories(settingsFile.getParent());
      try (var out = Files.newOutputStream(settingsFile)) {
        p.store(out, "DownStocks auto-trader");
      }
    } catch (Exception e) {
      throw new IllegalStateException("Could not save settings: " + e.getMessage());
    }
    boolean changed = s.enabled() != settings.enabled();
    settings = s;
    if (changed) say(s.enabled() ? "Auto-trader switched ON" : "Auto-trader switched OFF");
    return s;
  }

  public synchronized State state() {
    return new State(settings, hours.status(), tradesToday(), new ArrayList<>(watching.values()), new ArrayList<>(logLines));
  }

  private void say(String text) {
    String t = LocalDateTime.now(MarketHours.IST).toLocalTime().withNano(0).toString();
    logLines.addFirst(new LogLine(t, text));
    while (logLines.size() > 300) logLines.removeLast();
    log.info("[auto] {}", text);
  }

  public long ownerId() {
    return ownerId;
  }

  /** Bot trades today, counted from the journal so a restart does not reset the limit. */
  private int tradesToday() {
    LocalDate today = hours.today();
    int n = 0;
    for (JournalEntry j : journal.findByUserId(ownerId)) {
      if (SETUP.equals(j.setup) && today.equals(j.tradeDate) && !"SKIPPED".equals(j.status)) n++;
    }
    return n;
  }

  @Scheduled(fixedDelay = 30_000, initialDelay = 20_000)
  public synchronized void tick() {
    Settings s = settings;
    if (!s.enabled() || !hours.isOpen() || hours.alwaysOpen()) return;
    LocalDate today = hours.today();
    if (!today.equals(day)) {
      day = today;
      watching.clear();
      say("New trading day " + today + ". Watching for flag breakouts.");
    }
    LocalTime now = hours.now().toLocalTime();
    if (now.isBefore(LocalTime.parse(s.earliest()))) return;
    boolean entriesAllowed = now.isBefore(LocalTime.parse(s.cutoff())) && tradesToday() < s.maxTradesPerDay();
    try {
      if (System.currentTimeMillis() - lastFullScan > 300_000 && entriesAllowed) {
        lastFullScan = System.currentTimeMillis();
        discover(s);
      }
      if (entriesAllowed && !watching.isEmpty()) checkTriggers(s, now);
    } catch (Exception e) {
      say("Error: " + e.getMessage());
      log.warn("Auto-trader tick failed", e);
    }
  }

  /** Full scan: add or refresh flags on strong, liquid stocks trending above VWAP. */
  private void discover(Settings s) {
    ScanService.Result r = scanner.scan(true, null);
    int added = 0;
    for (ScanService.Row row : r.rows()) {
      if (row.flag() == null || row.instrumentKey() == null) continue;
      if (row.relVolume() < s.minRelVolume() || row.turnoverCr() < s.minTurnoverCr() || row.changePct() <= 0 || row.trendBars() < 9) continue;
      Watch w = watching.get(row.symbol());
      if (w != null && !"WATCHING".equals(w.state())) continue;
      if (w == null) added++;
      watching.put(row.symbol(), new Watch(row.symbol(), row.instrumentKey(), row.flag(),
          w == null ? row.time() : w.foundAt(), "WATCHING", String.format("box %.2f–%.2f, push %.2f%%, %.1fx volume",
              row.flag().boxLow(), row.flag().breakout(), row.flag().pushPct(), row.flag().volumeRatio())));
    }
    say("Scanned " + r.count() + " stocks: " + watching.values().stream().filter(x -> "WATCHING".equals(x.state())).count()
        + " flags on watch" + (added > 0 ? " (" + added + " new)" : ""));
  }

  /** Looks at the last CLOSED 5-minute candle of each watched stock. */
  private void checkTriggers(Settings s, LocalTime now) {
    List<String> symbols = watching.values().stream().filter(w -> "WATCHING".equals(w.state())).map(Watch::symbol).toList();
    if (symbols.isEmpty()) return;
    ScanService.Result fresh = scanner.scan(true, symbols);
    for (ScanService.Row row : fresh.rows()) {
      Watch w = watching.get(row.symbol());
      if (w == null || !"WATCHING".equals(w.state())) continue;
      List<ScanService.Bar> bars = row.recent();
      ScanService.Bar closed = lastClosed(bars, now);
      if (closed == null) continue;
      ScanService.Flag f = w.flag();
      // Only candles after the box was found count as a breakout or a breakdown.
      if (closed.time().substring(11, 16).compareTo(w.foundAt()) < 0) continue;
      if (closed.c() < f.boxLow()) {
        watching.put(w.symbol(), new Watch(w.symbol(), w.key(), f, w.foundAt(), "CANCELLED",
            "5m candle " + closed.time().substring(11, 16) + " closed " + closed.c() + " below the box"));
        say(w.symbol() + ": plan cancelled, candle closed below the box at " + closed.c());
        continue;
      }
      if (closed.c() <= f.breakout()) continue;
      if (closed.v() < f.triggerVolume()) {
        say(w.symbol() + ": closed above " + f.breakout() + " but volume " + closed.v() + " < " + f.triggerVolume() + ", skipped");
        watching.put(w.symbol(), new Watch(w.symbol(), w.key(), f, w.foundAt(), "SKIPPED", "breakout on weak volume"));
        continue;
      }
      Quote q = quotes.get(w.key());
      double ltp = q == null ? closed.c() : q.ltp();
      double risk = ltp - f.stop();
      double noChase = f.breakout() + 0.3 * (f.entry() - f.stop());
      if (risk <= 0 || ltp > noChase) {
        watching.put(w.symbol(), new Watch(w.symbol(), w.key(), f, w.foundAt(), "SKIPPED",
            String.format("price %.2f past the no-chase level %.2f", ltp, noChase)));
        say(w.symbol() + String.format(": triggered but price %.2f is past no-chase %.2f, skipped", ltp, noChase));
        continue;
      }
      int qty = (int) Math.floor(s.riskPerTrade() / risk);
      double budget = orders.funds(ownerId).available() * 0.9;
      qty = (int) Math.min(qty, Math.floor(budget / (ltp * 0.2)));
      if (qty < 1) {
        say(w.symbol() + ": not enough funds for even 1 share, skipped");
        continue;
      }
      double target = Math.round((ltp + 1.5 * risk) * 20) / 20.0;
      String plan = String.format("Flag box %.2f–%.2f (found %s). Trigger: 5m candle %s closed %.2f on %,d volume (need %,d). "
          + "Entry ~%.2f, stop %.2f, target %.2f (1.5R), risk ~₹%.0f.", f.boxLow(), f.breakout(), w.foundAt(),
          closed.time().substring(11, 16), closed.c(), closed.v(), f.triggerVolume(), ltp, f.stop(), target, risk * qty);
      try {
        PaperOrder o = orders.place(ownerId, new OrderRequest(w.key(), Side.BUY, Product.MIS, OrderType.MARKET, qty, 0, 0, false,
            f.stop(), target, SETUP, plan));
        watching.put(w.symbol(), new Watch(w.symbol(), w.key(), f, w.foundAt(), "TRADED",
            String.format("bought %d @ %.2f, stop %.2f, target %.2f", qty, o.avgPrice, f.stop(), target)));
        say(String.format("%s: BUY %d at market (~%.2f). Stop %.2f, target %.2f.", w.symbol(), qty, o.avgPrice, f.stop(), target));
        events.add(ownerId, "success", "Auto-trader bought " + qty + " " + w.symbol(), o.id);
      } catch (OrderService.Rejected e) {
        say(w.symbol() + ": order rejected: " + e.getMessage());
        watching.put(w.symbol(), new Watch(w.symbol(), w.key(), f, w.foundAt(), "SKIPPED", e.getMessage()));
      }
      if (tradesToday() >= s.maxTradesPerDay()) {
        say("Reached " + s.maxTradesPerDay() + " trade(s) for today. No more entries.");
        return;
      }
    }
  }

  /** The newest bar whose 5 minutes are over. */
  static ScanService.Bar lastClosed(List<ScanService.Bar> bars, LocalTime now) {
    for (int i = bars.size() - 1; i >= 0; i--) {
      LocalTime start = LocalTime.parse(bars.get(i).time().substring(11, 16));
      if (!start.plusMinutes(5).isAfter(now)) return bars.get(i);
    }
    return null;
  }
}
