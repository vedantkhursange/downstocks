package com.downstocks.trading;

import com.downstocks.market.Instrument;
import com.downstocks.market.InstrumentService;
import com.downstocks.market.MarketHours;
import com.downstocks.market.Quote;
import com.downstocks.market.QuoteDemand;
import com.downstocks.market.QuoteService;
import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Places, modifies, cancels and fills paper orders. Every state change goes through one lock, so the
 * matching engine and the API never race each other.
 */
@Service
public class OrderService implements QuoteDemand {
  private static final EnumSet<OrderStatus> WORKING = EnumSet.of(OrderStatus.OPEN, OrderStatus.TRIGGER_PENDING);

  /** Thrown for orders the platform refuses; the message is shown to the user. */
  public static class Rejected extends RuntimeException {
    public Rejected(String message) {
      super(message);
    }
  }

  public record FundsView(
      double cash, double usedMargin, double blockedForOrders, double available, double totalAdded,
      double realisedToday, double chargesToday, double unrealised, double holdingsValue) {}

  private final Repos.Orders orders;
  private final Repos.Trades trades;
  private final Repos.Accounts accounts;
  private final Repos.Funds funds;
  private final InstrumentService instruments;
  private final QuoteService quotes;
  private final PositionService positions;
  private final MarketHours hours;
  private final Events events;
  private final ObjectProvider<TradeListener> listeners;
  private final double startingFunds;
  private double maxFunds = 1_00_00_00_000; // ₹100 crore of added virtual money per account
  private final Object lock = new Object();
  private volatile Set<String> workingKeys = Set.of();
  private volatile Set<String> positionKeys = Set.of();
  private final com.downstocks.auth.RateLimiter limiter;

  public OrderService(
      Repos.Orders orders, Repos.Trades trades, Repos.Accounts accounts, Repos.Funds funds,
      InstrumentService instruments, QuoteService quotes, PositionService positions, MarketHours hours, Events events,
      ObjectProvider<TradeListener> listeners, com.downstocks.auth.RateLimiter limiter,
      @Value("${downstocks.starting-funds:100000}") double startingFunds) {
    this.limiter = limiter;
    this.orders = orders;
    this.trades = trades;
    this.accounts = accounts;
    this.funds = funds;
    this.instruments = instruments;
    this.quotes = quotes;
    this.positions = positions;
    this.hours = hours;
    this.events = events;
    this.listeners = listeners;
    this.startingFunds = startingFunds;
  }

  @PostConstruct
  void init() {
    refreshWorkingKeys();
    refreshPositionKeys();
  }

  /** Creates a new user's account with the starting virtual balance. */
  @Transactional
  public void openAccount(long userId) {
    if (accounts.findById(userId).isPresent()) return;
    Account a = new Account();
    a.userId = userId;
    a.cash = startingFunds;
    a.totalAdded = startingFunds;
    a.createdAt = Instant.now();
    accounts.save(a);
    FundTxn t = new FundTxn();
    t.userId = userId;
    t.time = Instant.now();
    t.kind = "OPENING";
    t.amount = startingFunds;
    t.balanceAfter = startingFunds;
    t.note = "Opening virtual balance";
    funds.save(t);
  }

  /** After an account is deleted: drop it from in-memory state. */
  public void forgetUser(long userId) {
    events.forget(userId);
    synchronized (lock) {
      refreshWorkingKeys();
      refreshPositionKeys();
    }
  }

  @Override
  public Set<String> keysNeedingQuotes() {
    Set<String> keys = new HashSet<>(workingKeys);
    keys.addAll(positionKeys);
    return keys;
  }

  /** Re-reads which instruments anyone holds; also on a timer in case of a missed update. */
  @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
  public void refreshPositionKeys() {
    positionKeys = Set.copyOf(trades.openPositionKeys());
  }

  private void refreshWorkingKeys() {
    Set<String> keys = new HashSet<>();
    for (PaperOrder o : orders.findByStatusInOrderByIdAsc(WORKING)) keys.add(o.instrumentKey);
    workingKeys = keys;
  }

  // ---------------------------------------------------------------- placing

  @Transactional
  public PaperOrder place(long userId, OrderRequest r) {
    limiter.check("orders:" + userId, 30, 60_000, "Too many orders in a minute. Slow down a little.");
    synchronized (lock) {
      Instrument ins = instruments.get(r.instrumentKey());
      if (ins == null) throw new Rejected("Unknown instrument");
      if (ins.isIndex()) throw new Rejected("Indices cannot be traded directly. Trade its futures or options.");
      if (r.side() == null || r.orderType() == null) throw new Rejected("Choose Buy or Sell and an order type");
      Product product = r.product() == null ? Product.MIS : r.product();
      if (ins.isDerivative() && product == Product.CNC) throw new Rejected("F&O uses Intraday (MIS) or Carry forward (NRML)");
      if (!ins.isDerivative() && product == Product.NRML) throw new Rejected("Stocks use Intraday (MIS) or Delivery (CNC)");
      if (r.qty() <= 0) throw new Rejected("Quantity must be at least 1");
      if (ins.isDerivative() && r.qty() % ins.lotSize() != 0) {
        throw new Rejected("Quantity must be a multiple of the lot size (" + ins.lotSize() + ")");
      }
      boolean open = hours.isOpen();
      if (!open && !r.amo()) throw new Rejected("Market is closed. Tick AMO to queue the order for the next session.");
      if (open && hours.now().toLocalTime().isAfter(MarketHours.SQUARE_OFF) && product == Product.MIS && !hours.alwaysOpen()) {
        throw new Rejected("Intraday orders are closed after 15:20. Use Delivery or NRML.");
      }

      Quote q = quotes.get(ins.key());
      double ltp = q == null ? 0 : q.ltp();
      PaperOrder o = new PaperOrder();
      o.userId = userId;
      o.createdAt = Instant.now();
      o.updatedAt = o.createdAt;
      o.tradeDate = open ? hours.today() : nextSession();
      o.instrumentKey = ins.key();
      o.symbol = ins.symbol();
      o.instrumentType = ins.type();
      o.lotSize = ins.lotSize();
      o.side = r.side();
      o.product = product;
      o.orderType = r.orderType();
      o.qty = r.qty();
      o.price = roundToTick(r.price(), ins.tick());
      o.triggerPrice = roundToTick(r.triggerPrice(), ins.tick());
      o.amo = !open;
      o.stopLoss = roundToTick(r.stopLoss(), ins.tick());
      o.target = roundToTick(r.target(), ins.tick());
      o.tag = o.stopLoss > 0 || o.target > 0 ? "ENTRY" : "MANUAL";
      o.status = o.orderType == OrderType.SL || o.orderType == OrderType.SLM ? OrderStatus.TRIGGER_PENDING : OrderStatus.OPEN;

      validatePrices(o, ltp);
      checkFunds(o, ins, ltp);
      orders.save(o);
      if (o.stopLoss > 0 || o.target > 0) {
        o.groupId = "G" + o.id;
        orders.save(o);
        listeners.orderedStream().forEach(l -> l.onBracketPlaced(o, r));
      }
      events.add(userId, "info", "Order placed: " + describe(o), o.id);
      refreshWorkingKeys();
      if (open && q != null) evaluate(o, q);
      return o;
    }
  }

  private LocalDate nextSession() {
    LocalDate d = hours.today();
    if (hours.isTradingDay(d) && hours.now().toLocalTime().isBefore(MarketHours.OPEN)) return d;
    do {
      d = d.plusDays(1);
    } while (!hours.isTradingDay(d));
    return d;
  }

  private void validatePrices(PaperOrder o, double ltp) {
    switch (o.orderType) {
      case LIMIT -> {
        if (o.price <= 0) throw new Rejected("Enter a limit price");
      }
      case SL -> {
        if (o.triggerPrice <= 0 || o.price <= 0) throw new Rejected("SL orders need a trigger price and a limit price");
        if (o.side == Side.SELL && o.price > o.triggerPrice) throw new Rejected("For a sell SL the limit price must be at or below the trigger");
        if (o.side == Side.BUY && o.price < o.triggerPrice) throw new Rejected("For a buy SL the limit price must be at or above the trigger");
      }
      case SLM -> {
        if (o.triggerPrice <= 0) throw new Rejected("SL-M orders need a trigger price");
      }
      default -> {}
    }
    if ((o.orderType == OrderType.SL || o.orderType == OrderType.SLM) && ltp > 0 && !o.amo) {
      if (o.side == Side.SELL && o.triggerPrice >= ltp) throw new Rejected("A sell stop's trigger must be below the current price (" + ltp + ")");
      if (o.side == Side.BUY && o.triggerPrice <= ltp) throw new Rejected("A buy stop's trigger must be above the current price (" + ltp + ")");
    }
    if (o.stopLoss > 0 && o.target > 0) {
      boolean ok = o.side == Side.BUY ? o.stopLoss < o.target : o.stopLoss > o.target;
      if (!ok) throw new Rejected("Stop must be below the target for a buy (above it for a sell)");
    }
  }

  /** Extra margin this order would need if it filled, or 0 when it only reduces a position. */
  private double marginFor(PaperOrder o, Instrument ins, double refPrice, PositionService.Book b) {
    int signed = o.side == Side.BUY ? o.qty : -o.qty;
    int after = b.net + signed;
    if (Math.abs(after) <= Math.abs(b.net) && Integer.signum(after) * Integer.signum(b.net) >= 0) return 0;
    int added = Math.abs(after) - (Integer.signum(after) == Integer.signum(b.net) ? Math.abs(b.net) : 0);
    int signedAdded = Integer.signum(after) * added;
    return Margin.required(ins.type(), o.product, signedAdded, refPrice, ins.strike());
  }

  private void checkFunds(PaperOrder o, Instrument ins, double ltp) {
    PositionService.Book b = positions.book(o.userId, ins.key(), o.product);
    if (o.product == Product.CNC && o.side == Side.SELL && b.net < o.qty) {
      throw new Rejected("You hold " + Math.max(0, b.net) + " shares in delivery. Short selling needs Intraday.");
    }
    double ref = o.orderType == OrderType.LIMIT || o.orderType == OrderType.SL ? o.price
        : o.orderType == OrderType.SLM ? Math.max(o.triggerPrice, ltp) : ltp;
    if (ref <= 0) throw new Rejected("No price available for " + ins.symbol() + " yet. Try again in a few seconds.");
    double need = marginFor(o, ins, ref, b);
    FundsView f = funds(o.userId);
    if (need > f.available() + 0.01) {
      throw new Rejected(String.format("Not enough funds: need ₹%,.2f, available ₹%,.2f", need, f.available()));
    }
  }

  // ---------------------------------------------------------------- changing

  @Transactional
  public PaperOrder modify(long userId, long id, Integer qty, Double price, Double trigger) {
    synchronized (lock) {
      PaperOrder o = orders.findByIdAndUserId(id, userId).orElseThrow(() -> new Rejected("Order not found"));
      if (!o.isWorking()) throw new Rejected("Only open orders can be modified");
      Instrument ins = instruments.get(o.instrumentKey);
      double tick = ins == null ? 0.05 : ins.tick();
      if (qty != null) {
        if (qty <= 0 || qty % o.lotSize != 0) throw new Rejected("Quantity must be a positive multiple of " + o.lotSize);
        o.qty = qty;
      }
      if (price != null) o.price = roundToTick(price, tick);
      if (trigger != null) o.triggerPrice = roundToTick(trigger, tick);
      Quote q = quotes.peek(o.instrumentKey);
      if (o.status == OrderStatus.TRIGGER_PENDING) validatePrices(o, q == null ? 0 : q.ltp());
      o.updatedAt = Instant.now();
      o.seen = true;
      orders.save(o);
      events.add(userId, "info", "Order modified: " + describe(o), o.id);
      return o;
    }
  }

  @Transactional
  public PaperOrder cancel(long userId, long id) {
    synchronized (lock) {
      PaperOrder o = orders.findByIdAndUserId(id, userId).orElseThrow(() -> new Rejected("Order not found"));
      if (!o.isWorking()) throw new Rejected("Order is already " + o.status.name().toLowerCase());
      cancelInternal(o, "Cancelled by you");
      refreshWorkingKeys();
      return o;
    }
  }

  private void cancelInternal(PaperOrder o, String why) {
    o.status = OrderStatus.CANCELLED;
    o.message = why;
    o.updatedAt = Instant.now();
    orders.save(o);
    events.add(o.userId, "warn", "Order cancelled: " + describe(o) + " (" + why + ")", o.id);
  }

  /** Cancels the position's open orders, then closes it at market. */
  @Transactional
  public PaperOrder exitPosition(long userId, String instrumentKey, Product product) {
    synchronized (lock) {
      PositionService.Book b = positions.book(userId, instrumentKey, product);
      if (b.net == 0) throw new Rejected("No open position to exit");
      if (!hours.isOpen()) throw new Rejected("Market is closed");
      for (PaperOrder o : orders.findByUserIdAndStatusInOrderByIdAsc(userId, WORKING)) {
        if (o.instrumentKey.equals(instrumentKey) && o.product == product) cancelInternal(o, "Position exited");
      }
      PaperOrder o = systemOrder(userId, instrumentKey, product, b.net > 0 ? Side.SELL : Side.BUY, Math.abs(b.net), "EXIT", b.lastGroupId);
      Quote q = quotes.get(instrumentKey);
      if (q != null) evaluate(o, q);
      refreshWorkingKeys();
      return o;
    }
  }

  private PaperOrder systemOrder(long userId, String key, Product product, Side side, int qty, String tag, String groupId) {
    Instrument ins = instruments.get(key);
    PaperOrder o = new PaperOrder();
    o.userId = userId;
    o.createdAt = Instant.now();
    o.updatedAt = o.createdAt;
    o.tradeDate = hours.today();
    o.instrumentKey = key;
    o.symbol = ins == null ? key : ins.symbol();
    o.instrumentType = ins == null ? "EQ" : ins.type();
    o.lotSize = ins == null ? 1 : ins.lotSize();
    o.side = side;
    o.product = product;
    o.orderType = OrderType.MARKET;
    o.status = OrderStatus.OPEN;
    o.qty = qty;
    o.tag = tag;
    o.groupId = groupId;
    orders.save(o);
    return o;
  }

  // ---------------------------------------------------------------- matching

  /** Called by the engine every second while the market is open. */
  @Transactional
  public void matchAll() {
    synchronized (lock) {
      LocalDate today = hours.today();
      for (PaperOrder o : orders.findByStatusInOrderByIdAsc(WORKING)) {
        if (o.tradeDate != null && o.tradeDate.isAfter(today) && !hours.alwaysOpen()) continue;
        Quote q = quotes.get(o.instrumentKey);
        if (q == null || q.ltp() <= 0) continue;
        if (!hours.alwaysOpen() && !q.fresh(30_000)) continue;
        evaluate(o, q);
      }
      refreshWorkingKeys();
    }
  }

  private void evaluate(PaperOrder o, Quote q) {
    double ltp = q.ltp();
    boolean buy = o.side == Side.BUY;
    boolean firstLook = !o.seen;
    o.seen = true;
    switch (o.orderType) {
      case MARKET -> fill(o, ltp);
      case LIMIT -> {
        if (buy ? ltp <= o.price : ltp >= o.price) fill(o, firstLook ? ltp : o.price);
        else orders.save(o);
      }
      case SL, SLM -> {
        if (o.status == OrderStatus.TRIGGER_PENDING) {
          boolean hit = buy ? ltp >= o.triggerPrice : ltp <= o.triggerPrice;
          if (!hit) {
            orders.save(o);
            return;
          }
          o.status = OrderStatus.OPEN;
          events.add(o.userId, "info", "Stop triggered: " + describe(o) + " at " + ltp, o.id);
        }
        if (o.orderType == OrderType.SLM) {
          fill(o, ltp);
        } else if (buy ? ltp <= o.price : ltp >= o.price) {
          fill(o, ltp);
        } else {
          orders.save(o);
        }
      }
    }
  }

  private void fill(PaperOrder o, double price) {
    Instrument ins = instruments.get(o.instrumentKey);
    PositionService.Book b = positions.book(o.userId, o.instrumentKey, o.product);
    double realised = b.apply(o.side, o.qty, price);
    Charges.Breakdown ch = Charges.estimate(o.instrumentType, o.product, o.side, o.qty, price);

    Trade t = new Trade();
    t.userId = o.userId;
    t.orderId = o.id;
    t.time = Instant.now();
    t.tradeDate = hours.today();
    t.instrumentKey = o.instrumentKey;
    t.symbol = o.symbol;
    t.instrumentType = o.instrumentType;
    t.side = o.side;
    t.product = o.product;
    t.qty = o.qty;
    t.price = price;
    t.charges = ch.total();
    t.realisedPnl = Charges.round(realised);
    t.groupId = o.groupId;
    t.tag = o.tag;
    trades.save(t);

    Account a = accounts.findById(o.userId).orElseThrow();
    if (o.product == Product.CNC) a.cash += o.side == Side.BUY ? -o.qty * price : o.qty * price;
    else a.cash += realised;
    a.cash -= ch.total();
    a.cash = Charges.round(a.cash);
    accounts.save(a);

    o.status = OrderStatus.COMPLETE;
    o.filledQty = o.qty;
    o.avgPrice = price;
    o.updatedAt = Instant.now();
    o.message = null;
    orders.save(o);
    events.add(o.userId, "success", "Executed: " + o.side + " " + o.qty + " " + o.symbol + " @ " + price, o.id);

    // A filled entry places its stop and target; they share a group so one cancels the other.
    if ("ENTRY".equals(o.tag) && (o.stopLoss > 0 || o.target > 0)) {
      Side exit = o.side == Side.BUY ? Side.SELL : Side.BUY;
      if (o.stopLoss > 0) {
        PaperOrder s = systemOrder(o.userId, o.instrumentKey, o.product, exit, o.qty, "STOP", o.groupId);
        s.orderType = OrderType.SLM;
        s.status = OrderStatus.TRIGGER_PENDING;
        s.triggerPrice = o.stopLoss;
        orders.save(s);
        events.add(o.userId, "info", "Stop placed: " + describe(s), s.id);
      }
      if (o.target > 0) {
        PaperOrder g = systemOrder(o.userId, o.instrumentKey, o.product, exit, o.qty, "TARGET", o.groupId);
        g.orderType = OrderType.LIMIT;
        g.price = o.target;
        g.seen = true;
        orders.save(g);
        events.add(o.userId, "info", "Target placed: " + describe(g), g.id);
      }
    }
    if (o.groupId != null && List.of("STOP", "TARGET", "EXIT", "SQUAREOFF").contains(o.tag)) {
      for (PaperOrder other : orders.findByGroupId(o.groupId)) {
        if (!other.id.equals(o.id) && other.isWorking() && !"ENTRY".equals(other.tag)) {
          cancelInternal(other, o.tag.equals("TARGET") ? "Target filled" : o.tag.equals("STOP") ? "Stop filled" : "Position closed");
        }
      }
    }
    // Never let leftover exit orders open a new position by accident.
    if (b.net == 0) {
      for (PaperOrder other : orders.findByUserIdAndStatusInOrderByIdAsc(o.userId, WORKING)) {
        if (other.instrumentKey.equals(o.instrumentKey) && other.product == o.product
            && List.of("STOP", "TARGET").contains(other.tag)) {
          cancelInternal(other, "Position closed");
        }
      }
    }
    int netAfter = b.net;
    if (netAfter != 0 && !positionKeys.contains(o.instrumentKey)) {
      Set<String> keys = new HashSet<>(positionKeys);
      keys.add(o.instrumentKey);
      positionKeys = Set.copyOf(keys);
    }
    listeners.orderedStream().forEach(l -> l.onTrade(t, o, netAfter));
    if (ins == null) events.add(o.userId, "warn", "Instrument data missing for " + o.instrumentKey, o.id);
  }

  // ---------------------------------------------------------------- end of day

  private LocalDate lastSquareOff = LocalDate.MIN;
  private LocalDate lastStaleCheck = LocalDate.MIN;
  private LocalDate lastExpiry = LocalDate.MIN;

  /** Squares off intraday positions at 15:20 and expires day orders after 15:30, for every user. */
  @Transactional
  public void endOfDayChecks() {
    if (hours.alwaysOpen()) return;
    synchronized (lock) {
      LocalDate today = hours.today();
      LocalTime now = hours.now().toLocalTime();
      boolean tradingDay = hours.isTradingDay(today);
      boolean squareOffTime = tradingDay && !now.isBefore(MarketHours.SQUARE_OFF) && !today.equals(lastSquareOff);
      // Also once per day (e.g. after the server was down at 15:20): intraday positions left from an earlier day.
      boolean staleCheck = !today.equals(lastStaleCheck);
      if (squareOffTime || staleCheck) {
        lastStaleCheck = today;
        if (squareOffTime) lastSquareOff = today;
        if (squareOffTime) {
          for (PaperOrder o : orders.findByStatusInOrderByIdAsc(WORKING)) {
            if (o.product == Product.MIS && !o.amo) cancelInternal(o, "Intraday square-off");
          }
        }
        for (Long userId : new java.util.LinkedHashSet<>(trades.usersWithOpenIntraday())) {
          for (PositionService.Book b : positions.books(userId).values()) {
            if (b.product != Product.MIS || b.net == 0) continue;
            boolean stale = b.lastTradeDate != null && b.lastTradeDate.isBefore(today);
            if (!squareOffTime && !stale) continue;
            if (!squareOffTime) {
              for (PaperOrder o : orders.findByUserIdAndStatusInOrderByIdAsc(userId, WORKING)) {
                if (o.product == Product.MIS && o.instrumentKey.equals(b.key) && !o.amo) cancelInternal(o, "Intraday square-off");
              }
            }
            PaperOrder o = systemOrder(userId, b.key, Product.MIS, b.net > 0 ? Side.SELL : Side.BUY, Math.abs(b.net), "SQUAREOFF", b.lastGroupId);
            Quote q = quotes.get(b.key);
            if (q != null) {
              evaluate(o, q);
              events.add(userId, "warn", "Auto square-off: " + o.symbol + " closed at " + o.avgPrice, o.id);
            }
          }
        }
      }
      if (!now.isBefore(MarketHours.CLOSE) && !today.equals(lastExpiry)) {
        lastExpiry = today;
        for (PaperOrder o : orders.findByStatusInOrderByIdAsc(WORKING)) {
          if (o.tradeDate == null || !o.tradeDate.isAfter(today)) cancelInternal(o, "Expired at end of day");
        }
      }
      refreshWorkingKeys();
    }
  }

  // ---------------------------------------------------------------- funds

  public FundsView funds(long userId) {
    Account a = accounts.findById(userId).orElseThrow(() -> new Rejected("Account not found"));
    Map<String, PositionService.Book> books = positions.books(userId);
    double used = positions.usedMargin(books);
    double blocked = 0;
    for (PaperOrder o : orders.findByUserIdAndStatusInOrderByIdAsc(userId, WORKING)) {
      if (!"ENTRY".equals(o.tag) && !"MANUAL".equals(o.tag)) continue;
      Instrument ins = instruments.get(o.instrumentKey);
      if (ins == null) continue;
      PositionService.Book b = books.getOrDefault(PositionService.bookKey(o.instrumentKey, o.product),
          positions.book(userId, o.instrumentKey, o.product));
      Quote q = quotes.peek(o.instrumentKey);
      double ref = o.price > 0 ? o.price : o.triggerPrice > 0 ? o.triggerPrice : q == null ? 0 : q.ltp();
      blocked += marginFor(o, ins, ref, b);
    }
    double realised = 0, charges = 0, unrealised = 0, holdings = 0;
    for (PositionService.Book b : books.values()) {
      realised += b.realisedToday;
      charges += b.chargesToday;
      if (b.net == 0) continue;
      Quote q = quotes.peek(b.key);
      double ltp = q == null ? b.avg : q.ltp();
      if (b.product == Product.CNC) holdings += ltp * b.net;
      else unrealised += (ltp - b.avg) * b.net;
    }
    double available = a.cash - used - blocked + Math.min(0, unrealised);
    return new FundsView(Charges.round(a.cash), Charges.round(used), Charges.round(blocked), Charges.round(available),
        Charges.round(a.totalAdded), Charges.round(realised), Charges.round(charges), Charges.round(unrealised),
        Charges.round(holdings));
  }

  /** Adds (or with a negative amount, withdraws) virtual money. Capped so nobody can create absurd balances. */
  @Transactional
  public FundsView addFunds(long userId, double amount, String note) {
    if (amount == 0 || Double.isNaN(amount) || Double.isInfinite(amount)) throw new Rejected("Enter an amount");
    synchronized (lock) {
      Account a = accounts.findById(userId).orElseThrow(() -> new Rejected("Account not found"));
      if (amount > 0 && a.totalAdded + amount > maxFunds) {
        throw new Rejected(String.format("Practice accounts can hold up to ₹%,.0f of added virtual money.", maxFunds));
      }
      if (amount < 0 && -amount > funds(userId).available()) throw new Rejected("You can only withdraw available funds");
      a.cash = Charges.round(a.cash + amount);
      a.totalAdded = Charges.round(a.totalAdded + amount);
      accounts.save(a);
      FundTxn t = new FundTxn();
      t.userId = userId;
      t.time = Instant.now();
      t.kind = amount > 0 ? "ADD" : "WITHDRAW";
      t.amount = amount;
      t.balanceAfter = a.cash;
      t.note = note == null || note.isBlank() ? (amount > 0 ? "Virtual funds added" : "Virtual funds withdrawn")
          : note.substring(0, Math.min(200, note.length()));
      funds.save(t);
      events.add(userId, "success", (amount > 0 ? "Added ₹" : "Withdrew ₹") + String.format("%,.0f", Math.abs(amount)), null);
      return funds(userId);
    }
  }

  /** Admin: puts an account back to the starting balance and cancels its open orders. Past trades stay. */
  @Transactional
  public FundsView resetFunds(long userId) {
    synchronized (lock) {
      for (PaperOrder o : orders.findByUserIdAndStatusInOrderByIdAsc(userId, WORKING)) cancelInternal(o, "Account reset");
      Account a = accounts.findById(userId).orElseThrow(() -> new Rejected("Account not found"));
      double delta = startingFunds - a.cash;
      a.cash = startingFunds;
      a.totalAdded = Charges.round(a.totalAdded + delta);
      accounts.save(a);
      FundTxn t = new FundTxn();
      t.userId = userId;
      t.time = Instant.now();
      t.kind = "RESET";
      t.amount = delta;
      t.balanceAfter = a.cash;
      t.note = "Balance reset to the starting amount";
      funds.save(t);
      refreshWorkingKeys();
      return funds(userId);
    }
  }

  // ---------------------------------------------------------------- helpers

  static double roundToTick(double price, double tick) {
    if (price <= 0 || tick <= 0) return Math.max(0, price);
    return Math.round(Math.round(price / tick) * tick * 100.0) / 100.0;
  }

  static String describe(PaperOrder o) {
    String px = switch (o.orderType) {
      case MARKET -> "MKT";
      case LIMIT -> "@ " + o.price;
      case SL -> "trg " + o.triggerPrice + " / " + o.price;
      case SLM -> "trg " + o.triggerPrice;
    };
    return o.side + " " + o.qty + " " + o.symbol + " " + o.product + " " + px;
  }
}
