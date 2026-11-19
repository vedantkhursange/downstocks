package com.downstocks.trading;

import com.downstocks.market.Instrument;
import com.downstocks.market.InstrumentService;
import com.downstocks.market.MarketHours;
import com.downstocks.market.Quote;
import com.downstocks.market.QuoteService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Rebuilds positions and holdings by replaying fills with average-cost accounting. */
@Service
public class PositionService {

  /** Running state of one instrument in one product. net is signed: positive long, negative short. */
  public static final class Book {
    public final String key;
    public final Product product;
    public String symbol;
    public String type;
    public int net;
    public double avg;
    public LocalDate lastTradeDate;
    public String lastGroupId;
    // Today's activity.
    public int buyQty;
    public double buyValue;
    public int sellQty;
    public double sellValue;
    public double realisedToday;
    public double chargesToday;
    public int boughtToday;

    Book(String key, Product product) {
      this.key = key;
      this.product = product;
    }

    /** Applies a fill and returns the P&L it realises. */
    public double apply(Side side, int qty, double price) {
      int signed = side == Side.BUY ? qty : -qty;
      if (net == 0 || Integer.signum(net) == Integer.signum(signed)) {
        avg = (Math.abs(net) * avg + qty * price) / (Math.abs(net) + qty);
        net += signed;
        return 0;
      }
      int closing = Math.min(Math.abs(net), qty);
      double realised = (price - avg) * closing * Integer.signum(net);
      net += signed;
      if (net == 0) avg = 0;
      else if (Integer.signum(net) == Integer.signum(signed)) avg = price;
      return realised;
    }
  }

  public record PositionView(
      String instrumentKey, String symbol, String instrumentType, Product product, int netQty, double avgPrice,
      int buyQty, double buyAvg, int sellQty, double sellAvg, double ltp, double changePct, double realised,
      double unrealised, double pnl, double charges, int lotSize, String groupId) {}

  public record HoldingView(
      String instrumentKey, String symbol, int qty, int t1Qty, double avgPrice, double ltp, double prevClose,
      double invested, double current, double pnl, double pnlPct, double dayPnl, double dayPct) {}

  private final Repos.Trades trades;
  private final QuoteService quotes;
  private final InstrumentService instruments;
  private final MarketHours hours;

  public PositionService(Repos.Trades trades, QuoteService quotes, InstrumentService instruments, MarketHours hours) {
    this.trades = trades;
    this.quotes = quotes;
    this.instruments = instruments;
    this.hours = hours;
  }

  public static String bookKey(String instrumentKey, Product product) {
    return instrumentKey + "#" + product;
  }

  /** Every book of one user, replayed from their fills in order. */
  public Map<String, Book> books(long userId) {
    return replay(trades.findByUserIdOrderByIdAsc(userId));
  }

  public Book book(long userId, String instrumentKey, Product product) {
    Map<String, Book> all = replay(trades.findByUserIdAndInstrumentKeyOrderByIdAsc(userId, instrumentKey));
    return all.getOrDefault(bookKey(instrumentKey, product), new Book(instrumentKey, product));
  }

  private Map<String, Book> replay(List<Trade> list) {
    LocalDate today = hours.today();
    Map<String, Book> books = new LinkedHashMap<>();
    for (Trade t : list) {
      Book b = books.computeIfAbsent(bookKey(t.instrumentKey, t.product), k -> new Book(t.instrumentKey, t.product));
      b.symbol = t.symbol;
      b.type = t.instrumentType;
      b.apply(t.side, t.qty, t.price);
      b.lastTradeDate = t.tradeDate;
      if (t.groupId != null) b.lastGroupId = t.groupId;
      if (today.equals(t.tradeDate)) {
        if (t.side == Side.BUY) {
          b.buyQty += t.qty;
          b.buyValue += t.qty * t.price;
          b.boughtToday += t.qty;
        } else {
          b.sellQty += t.qty;
          b.sellValue += t.qty * t.price;
        }
        b.realisedToday += t.realisedPnl;
        b.chargesToday += t.charges;
      }
    }
    return books;
  }

  /** Margin blocked by open intraday and carry-forward positions. Delivery is paid in cash instead. */
  public double usedMargin(Map<String, Book> books) {
    double used = 0;
    for (Book b : books.values()) {
      if (b.net == 0 || b.product == Product.CNC) continue;
      Instrument ins = instruments.get(b.key);
      used += Margin.required(b.type, b.product, b.net, b.avg, ins == null ? 0 : ins.strike());
    }
    return used;
  }

  /** Today's positions plus open carry-forward positions; delivery stock bought earlier lives in holdings. */
  public List<PositionView> positions(long userId) {
    LocalDate today = hours.today();
    List<PositionView> out = new ArrayList<>();
    for (Book b : books(userId).values()) {
      boolean tradedToday = today.equals(b.lastTradeDate) || b.buyQty + b.sellQty > 0;
      boolean open = b.net != 0 && b.product != Product.CNC;
      if (!tradedToday && !open) continue;
      Quote q = quotes.get(b.key);
      double ltp = q == null ? b.avg : q.ltp();
      double unrealised = b.net == 0 ? 0 : (ltp - b.avg) * b.net;
      Instrument ins = instruments.get(b.key);
      out.add(new PositionView(b.key, b.symbol, b.type, b.product, b.net, round(b.avg), b.buyQty,
          b.buyQty == 0 ? 0 : round(b.buyValue / b.buyQty), b.sellQty, b.sellQty == 0 ? 0 : round(b.sellValue / b.sellQty),
          ltp, q == null ? 0 : round(q.changePct()), round(b.realisedToday), round(unrealised),
          round(b.realisedToday + unrealised), round(b.chargesToday), ins == null ? 1 : ins.lotSize(), b.lastGroupId));
    }
    return out;
  }

  public List<HoldingView> holdings(long userId) {
    List<HoldingView> out = new ArrayList<>();
    for (Book b : books(userId).values()) {
      if (b.product != Product.CNC || b.net <= 0) continue;
      Quote q = quotes.get(b.key);
      double ltp = q == null ? b.avg : q.ltp();
      double prev = q == null || q.prevClose() <= 0 ? ltp : q.prevClose();
      double invested = b.avg * b.net;
      double current = ltp * b.net;
      int t1 = Math.min(b.net, b.boughtToday);
      out.add(new HoldingView(b.key, b.symbol, b.net, t1, round(b.avg), ltp, prev, round(invested), round(current),
          round(current - invested), invested == 0 ? 0 : round((current - invested) / invested * 100),
          round((ltp - prev) * b.net), prev == 0 ? 0 : round((ltp - prev) / prev * 100)));
    }
    return out;
  }

  static double round(double v) {
    return Math.round(v * 100.0) / 100.0;
  }
}
