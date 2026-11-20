package com.downstocks.web;

import com.downstocks.journal.JournalEntry;
import com.downstocks.journal.JournalService;
import com.downstocks.market.CandleService;
import com.downstocks.market.Instrument;
import com.downstocks.market.InstrumentService;
import com.downstocks.market.MarketHours;
import com.downstocks.market.Quote;
import com.downstocks.market.QuoteService;
import com.downstocks.market.WatchlistService;
import com.downstocks.options.OptionChainService;
import com.downstocks.scanner.AutoTrader;
import com.downstocks.scanner.ScanService;
import com.downstocks.trading.Charges;
import com.downstocks.trading.Events;
import com.downstocks.trading.Margin;
import com.downstocks.trading.OrderRequest;
import com.downstocks.trading.OrderService;
import com.downstocks.trading.PaperOrder;
import com.downstocks.trading.PositionService;
import com.downstocks.trading.Product;
import com.downstocks.trading.Repos;
import com.downstocks.trading.Side;
import com.downstocks.trading.Trade;
import com.downstocks.user.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The JSON API used by the web app and by automation. */
@RestController
@RequestMapping("/api")
public class Api {
  private final InstrumentService instruments;
  private final QuoteService quotes;
  private final CandleService candles;
  private final WatchlistService watchlists;
  private final OrderService orders;
  private final PositionService positions;
  private final Repos.Orders orderRepo;
  private final Repos.Trades tradeRepo;
  private final Repos.Funds fundRepo;
  private final Events events;
  private final JournalService journal;
  private final ScanService scanner;
  private final OptionChainService options;
  private final MarketHours hours;
  private final org.springframework.beans.factory.ObjectProvider<AutoTrader> bot;

  public Api(InstrumentService instruments, QuoteService quotes, CandleService candles,
      WatchlistService watchlists, OrderService orders, PositionService positions, Repos.Orders orderRepo,
      Repos.Trades tradeRepo, Repos.Funds fundRepo, Events events, JournalService journal, ScanService scanner,
      OptionChainService options, MarketHours hours,
      org.springframework.beans.factory.ObjectProvider<AutoTrader> bot) {
    this.instruments = instruments;
    this.quotes = quotes;
    this.candles = candles;
    this.watchlists = watchlists;
    this.orders = orders;
    this.positions = positions;
    this.orderRepo = orderRepo;
    this.tradeRepo = tradeRepo;
    this.fundRepo = fundRepo;
    this.events = events;
    this.journal = journal;
    this.scanner = scanner;
    this.options = options;
    this.hours = hours;
    this.bot = bot;
  }

  // ------------------------------------------------------------------ auth and status

  @GetMapping("/health")
  public Map<String, Object> health() {
    return Map.of("ok", true, "session", hours.status(), "time", hours.now().toString());
  }

  @GetMapping("/status")
  public Map<String, Object> status() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("session", hours.status());
    m.put("open", hours.isOpen());
    m.put("time", hours.now().toString());
    m.put("today", hours.today().toString());
    List<Map<String, Object>> idx = new ArrayList<>();
    for (String k : List.of("NSE_INDEX|Nifty 50", "NSE_INDEX|Nifty Bank", "BSE_INDEX|SENSEX", "NSE_INDEX|India VIX")) {
      Instrument i = instruments.get(k);
      Quote q = quotes.peek(k);
      if (i == null) continue;
      idx.add(quoteView(i, q));
    }
    m.put("indices", idx);
    m.put("lastEventId", events.lastId());
    m.put("practiceMode", hours.alwaysOpen());
    Long me = CurrentUser.idOrNull();
    m.put("autoTrader", me != null && bot.getIfAvailable() != null && bot.getIfAvailable().ownerId() == me);
    return m;
  }

  // ------------------------------------------------------------------ market data

  /** Indices and popular stocks with live prices, for the public home and markets pages. */
  @GetMapping("/market/overview")
  public Map<String, Object> overview() {
    List<String> idxKeys = List.of("NSE_INDEX|Nifty 50", "NSE_INDEX|Nifty Bank", "BSE_INDEX|SENSEX",
        "NSE_INDEX|Nifty Fin Service", "NSE_INDEX|India VIX");
    List<String> stockKeys = new ArrayList<>();
    for (String s : com.downstocks.market.WatchlistService.DEFAULT_STOCKS) {
      Instrument i = instruments.equity(s);
      if (i != null) stockKeys.add(i.key());
    }
    List<String> all = new ArrayList<>(idxKeys);
    all.addAll(stockKeys);
    Map<String, Quote> qs = quotes.getAll(all);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("indices", idxKeys.stream().filter(k -> instruments.get(k) != null).map(k -> quoteView(instruments.get(k), qs.get(k))).toList());
    m.put("stocks", stockKeys.stream().map(k -> quoteView(instruments.get(k), qs.get(k))).toList());
    m.put("session", hours.status());
    return m;
  }

  @GetMapping("/instruments/search")
  public List<Map<String, Object>> search(@RequestParam String q, @RequestParam(defaultValue = "30") int limit) {
    return instruments.search(q, Math.min(limit, 100)).stream().map(this::instrumentView).toList();
  }

  @GetMapping("/instruments/{key}")
  public Map<String, Object> instrument(@PathVariable String key) {
    Instrument i = require(key);
    Map<String, Object> m = instrumentView(i);
    m.put("quote", quoteView(i, quotes.get(key)));
    return m;
  }

  @GetMapping("/quotes")
  public List<Map<String, Object>> quotes(@RequestParam String keys) {
    List<String> list = Arrays.stream(keys.split(",")).map(String::trim).filter(s -> !s.isEmpty()).limit(200).toList();
    Map<String, Quote> qs = quotes.getAll(list);
    List<Map<String, Object>> out = new ArrayList<>();
    for (String k : list) {
      Instrument i = instruments.get(k);
      if (i != null) out.add(quoteView(i, qs.get(k)));
    }
    return out;
  }

  @GetMapping("/candles")
  public Map<String, Object> candles(@RequestParam String key, @RequestParam(defaultValue = "5m") String interval) {
    if (!CandleService.supported(interval)) throw new IllegalArgumentException("Unsupported interval " + interval);
    Instrument i = require(key);
    return Map.of("instrument", instrumentView(i), "interval", interval, "candles", candles.candles(key, interval));
  }

  // ------------------------------------------------------------------ watchlists

  @GetMapping("/watchlists")
  public List<WatchlistService.Watchlist> watchlists() {
    return watchlists.all(CurrentUser.id());
  }

  public record NameRequest(String name) {}

  public record KeyRequest(String instrumentKey) {}

  public record KeysRequest(List<String> keys) {}

  @PostMapping("/watchlists")
  public WatchlistService.Watchlist createWatchlist(@RequestBody NameRequest r) {
    return watchlists.create(CurrentUser.id(), r.name());
  }

  @PatchMapping("/watchlists/{id}")
  public WatchlistService.Watchlist renameWatchlist(@PathVariable long id, @RequestBody NameRequest r) {
    return watchlists.rename(CurrentUser.id(), id, r.name());
  }

  @DeleteMapping("/watchlists/{id}")
  public Map<String, Object> deleteWatchlist(@PathVariable long id) {
    watchlists.delete(CurrentUser.id(), id);
    return Map.of("ok", true);
  }

  @PostMapping("/watchlists/{id}/items")
  public WatchlistService.Watchlist addItem(@PathVariable long id, @RequestBody KeyRequest r) {
    return watchlists.add(CurrentUser.id(), id, r.instrumentKey());
  }

  @DeleteMapping("/watchlists/{id}/items")
  public WatchlistService.Watchlist removeItem(@PathVariable long id, @RequestParam String key) {
    return watchlists.remove(CurrentUser.id(), id, key);
  }

  @PutMapping("/watchlists/{id}/items")
  public WatchlistService.Watchlist reorder(@PathVariable long id, @RequestBody KeysRequest r) {
    return watchlists.reorder(CurrentUser.id(), id, r.keys());
  }

  // ------------------------------------------------------------------ orders

  @PostMapping("/orders")
  public PaperOrder place(@RequestBody OrderRequest r) {
    return orders.place(CurrentUser.id(), r);
  }

  public record ModifyRequest(Integer qty, Double price, Double triggerPrice) {}

  @PatchMapping("/orders/{id}")
  public PaperOrder modify(@PathVariable long id, @RequestBody ModifyRequest r) {
    return orders.modify(CurrentUser.id(), id, r.qty(), r.price(), r.triggerPrice());
  }

  @DeleteMapping("/orders/{id}")
  public PaperOrder cancel(@PathVariable long id) {
    return orders.cancel(CurrentUser.id(), id);
  }

  @GetMapping("/orders")
  public List<PaperOrder> orders(@RequestParam(required = false) String date) {
    long me = CurrentUser.id();
    if ("all".equals(date)) return orderRepo.findTop200ByUserIdOrderByIdDesc(me);
    LocalDate d = date == null ? hours.today() : LocalDate.parse(date);
    List<PaperOrder> list = new ArrayList<>(orderRepo.findByUserIdAndTradeDateOrderByIdDesc(me, d));
    // Working orders queued for a later session (AMO) also belong on today's screen.
    for (PaperOrder o : orderRepo.findByUserIdAndStatusInOrderByIdAsc(me, List.of(com.downstocks.trading.OrderStatus.OPEN,
        com.downstocks.trading.OrderStatus.TRIGGER_PENDING))) {
      if (list.stream().noneMatch(x -> x.id.equals(o.id))) list.add(0, o);
    }
    return list;
  }

  @GetMapping("/trades")
  public List<Trade> trades(@RequestParam(required = false) String date) {
    if ("all".equals(date)) {
      List<Trade> all = new ArrayList<>(tradeRepo.findByUserIdOrderByIdAsc(CurrentUser.id()));
      java.util.Collections.reverse(all);
      return all;
    }
    return tradeRepo.findByUserIdAndTradeDateOrderByIdDesc(CurrentUser.id(), date == null ? hours.today() : LocalDate.parse(date));
  }

  public record ChargesRequest(String instrumentKey, Side side, Product product, int qty, double price) {}

  @PostMapping("/orders/preview")
  public Map<String, Object> preview(@RequestBody ChargesRequest r) {
    Instrument i = require(r.instrumentKey());
    Product p = r.product() == null ? Product.MIS : r.product();
    double price = r.price() > 0 ? r.price() : quotes.get(i.key()) == null ? 0 : quotes.get(i.key()).ltp();
    Charges.Breakdown c = Charges.estimate(i.type(), p, r.side() == null ? Side.BUY : r.side(), r.qty(), price);
    double margin = Margin.required(i.type(), p, r.side() == Side.SELL ? -r.qty() : r.qty(), price, i.strike());
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("price", price);
    m.put("value", Math.round(r.qty() * price * 100) / 100.0);
    m.put("margin", Math.round(margin * 100) / 100.0);
    m.put("leverage", Margin.leverageLabel(i.type(), p));
    m.put("charges", c);
    m.put("chargesTotal", c.total());
    m.put("available", orders.funds(CurrentUser.id()).available());
    return m;
  }

  // ------------------------------------------------------------------ portfolio and funds

  @GetMapping("/positions")
  public List<PositionService.PositionView> positions() {
    return positions.positions(CurrentUser.id());
  }

  public record ExitRequest(String instrumentKey, Product product) {}

  @PostMapping("/positions/exit")
  public PaperOrder exit(@RequestBody ExitRequest r) {
    return orders.exitPosition(CurrentUser.id(), r.instrumentKey(), r.product());
  }

  @GetMapping("/holdings")
  public List<PositionService.HoldingView> holdings() {
    return positions.holdings(CurrentUser.id());
  }

  @GetMapping("/funds")
  public Map<String, Object> funds() {
    long me = CurrentUser.id();
    return Map.of("summary", orders.funds(me), "history", fundRepo.findByUserIdOrderByIdDesc(me));
  }

  public record AmountRequest(double amount, String note) {}

  @PostMapping("/funds/add")
  public OrderService.FundsView addFunds(@RequestBody AmountRequest r) {
    if (r.amount() <= 0) throw new OrderService.Rejected("Enter a positive amount to add");
    return orders.addFunds(CurrentUser.id(), r.amount(), r.note());
  }

  @PostMapping("/funds/withdraw")
  public OrderService.FundsView withdraw(@RequestBody AmountRequest r) {
    if (r.amount() <= 0) throw new OrderService.Rejected("Enter a positive amount to withdraw");
    return orders.addFunds(CurrentUser.id(), -r.amount(), r.note());
  }

  @GetMapping("/events")
  public List<Events.Event> events(@RequestParam(defaultValue = "0") long after) {
    return events.after(CurrentUser.id(), after);
  }

  // ------------------------------------------------------------------ journal, reports, scanner, options

  @GetMapping("/journal")
  public Map<String, Object> journal() {
    long me = CurrentUser.id();
    return Map.of("entries", journal.list(me), "stats", journal.stats(me));
  }

  @PatchMapping("/journal/{id}")
  public JournalEntry updateJournal(@PathVariable long id, @RequestBody JournalEntry patch) {
    return journal.update(CurrentUser.id(), id, patch);
  }

  @PostMapping("/journal/skipped")
  public JournalEntry addSkipped(@RequestBody JournalEntry e) {
    return journal.addSkipped(CurrentUser.id(), e);
  }

  @GetMapping("/reports/pnl")
  public List<Map<String, Object>> pnlByDay() {
    Map<LocalDate, double[]> days = new java.util.TreeMap<>();
    for (Trade t : tradeRepo.findByUserIdOrderByIdAsc(CurrentUser.id())) {
      double[] d = days.computeIfAbsent(t.tradeDate, k -> new double[4]);
      d[0] += t.realisedPnl;
      d[1] += t.charges;
      d[2] += 1;
      d[3] += t.qty * t.price;
    }
    List<Map<String, Object>> out = new ArrayList<>();
    double cumulative = 0;
    for (Map.Entry<LocalDate, double[]> e : days.entrySet()) {
      double net = e.getValue()[0] - e.getValue()[1];
      cumulative += net;
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("date", e.getKey().toString());
      m.put("gross", round(e.getValue()[0]));
      m.put("charges", round(e.getValue()[1]));
      m.put("net", round(net));
      m.put("cumulative", round(cumulative));
      m.put("trades", (int) e.getValue()[2]);
      m.put("turnover", round(e.getValue()[3]));
      out.add(m);
    }
    return out;
  }

  @GetMapping("/scan")
  public ScanService.Result scan(@RequestParam(defaultValue = "false") boolean refresh,
      @RequestParam(required = false) String symbols) {
    List<String> list = symbols == null ? null : Arrays.stream(symbols.split(",")).map(String::trim)
        .filter(s -> !s.isEmpty()).map(String::toUpperCase).toList();
    return scanner.scan(refresh, list);
  }

  @GetMapping("/options/underlyings")
  public List<String> underlyings() {
    return options.underlyings();
  }

  @GetMapping("/options/expiries")
  public List<Map<String, Object>> expiries(@RequestParam String underlying) {
    return options.expiries(underlying);
  }

  @GetMapping("/options/chain")
  public OptionChainService.Chain chain(@RequestParam String underlying, @RequestParam(required = false) Long expiry,
      @RequestParam(defaultValue = "12") int strikes) {
    return options.chain(underlying, expiry, Math.min(Math.max(strikes, 3), 40));
  }

  // ------------------------------------------------------------------ auto-trader

  /** The auto-trader runs only where it is switched on (never on the public site), and only for its owner. */
  private AutoTrader myBot() {
    AutoTrader b = bot.getIfAvailable();
    if (b == null || b.ownerId() != CurrentUser.id()) throw new NotFound();
    return b;
  }

  @GetMapping("/bot")
  public AutoTrader.State botState() {
    return myBot().state();
  }

  @PutMapping("/bot")
  public AutoTrader.State botUpdate(@RequestBody AutoTrader.Settings s) {
    AutoTrader b = myBot();
    b.update(s);
    return b.state();
  }

  // ------------------------------------------------------------------ practice mode

  public record PriceRequest(String instrumentKey, double ltp) {}

  /** Only in practice mode: set a price by hand to rehearse fills when the market is closed. */
  @PostMapping("/practice/price")
  public Map<String, Object> setPrice(@RequestBody PriceRequest r) {
    if (!CurrentUser.isAdmin()) throw new NotFound(); // prices are shared by everyone
    Instrument i = require(r.instrumentKey());
    Quote q = quotes.override(i.key(), r.ltp());
    orders.matchAll();
    return quoteView(i, q);
  }

  @DeleteMapping("/practice/price")
  public Map<String, Object> clearPrice(@RequestParam String key) {
    if (!CurrentUser.isAdmin()) throw new NotFound();
    quotes.clearOverride(key);
    return Map.of("ok", true);
  }

  // ------------------------------------------------------------------ helpers

  /** Answered as 404, so features that are switched off look like they don't exist. */
  public static class NotFound extends RuntimeException {}

  private Instrument require(String key) {
    Instrument i = instruments.get(key);
    if (i == null) throw new IllegalArgumentException("Unknown instrument " + key);
    return i;
  }

  private Map<String, Object> instrumentView(Instrument i) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("instrumentKey", i.key());
    m.put("symbol", i.symbol());
    m.put("name", i.name());
    m.put("segment", i.segment());
    m.put("type", i.type());
    m.put("lotSize", i.lotSize());
    m.put("tick", i.tick());
    m.put("expiry", i.expiry() == 0 ? null : i.expiry());
    m.put("strike", i.strike() == 0 ? null : i.strike());
    m.put("underlying", i.underlying().isEmpty() ? null : i.underlying());
    m.put("exchange", i.segment().startsWith("BSE") ? "BSE" : "NSE");
    return m;
  }

  private Map<String, Object> quoteView(Instrument i, Quote q) {
    Map<String, Object> m = instrumentView(i);
    if (q != null) {
      m.put("ltp", q.ltp());
      m.put("prevClose", q.prevClose());
      m.put("change", round(q.change()));
      m.put("changePct", round(q.changePct()));
      m.put("open", q.open());
      m.put("high", q.high());
      m.put("low", q.low());
      m.put("volume", q.volume());
      m.put("oi", q.oi());
      m.put("updated", q.updated());
    }
    return m;
  }

  private static double round(double v) {
    return Math.round(v * 100.0) / 100.0;
  }
}
