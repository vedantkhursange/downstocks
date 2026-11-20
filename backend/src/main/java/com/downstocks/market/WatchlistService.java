package com.downstocks.market;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OrderColumn;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Named watchlists of instrument keys, in the user's order. */
@Service
public class WatchlistService implements QuoteDemand {
  public static final int MAX_ITEMS = 100;
  public static final int MAX_LISTS = 10;

  @Entity(name = "Watchlist")
  public static class Watchlist {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @com.fasterxml.jackson.annotation.JsonIgnore
    public Long userId;

    public String name;
    public int position;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "watchlist_item")
    @OrderColumn(name = "idx")
    @Column(name = "instrument_key")
    public List<String> keys = new ArrayList<>();
  }

  public interface Lists extends JpaRepository<Watchlist, Long> {
    List<Watchlist> findByUserIdOrderByPositionAsc(Long userId);

    long countByUserId(Long userId);

    java.util.Optional<Watchlist> findByIdAndUserId(Long id, Long userId);
  }

  /** Popular large and mid caps: new users' first watchlist, and the public market page. */
  public static final List<String> DEFAULT_STOCKS = List.of(
      "RELIANCE", "HDFCBANK", "ICICIBANK", "SBIN", "INFY", "TCS", "TATASTEEL", "ITC", "LT", "AXISBANK",
      "BHARTIARTL", "KOTAKBANK", "MARUTI", "CIPLA", "FORTIS", "COFORGE", "MCX", "IREDA", "BAJFINANCE", "TMPV");
  private static final List<String> DEFAULT_INDICES = List.of(
      "NSE_INDEX|Nifty 50", "NSE_INDEX|Nifty Bank", "BSE_INDEX|SENSEX", "NSE_INDEX|Nifty Fin Service",
      "NSE_INDEX|India VIX");

  private final Lists lists;
  private final InstrumentService instruments;
  private volatile Set<String> allKeys = Set.of();

  public WatchlistService(Lists lists, InstrumentService instruments) {
    this.lists = lists;
    this.instruments = instruments;
  }

  @PostConstruct
  void init() {
    refresh();
  }

  /** Default watchlists for a new user. */
  @Transactional
  public void seedFor(long userId) {
    if (lists.countByUserId(userId) == 0) {
      Watchlist a = new Watchlist();
      a.userId = userId;
      a.name = "Practice";
      a.position = 0;
      for (String s : DEFAULT_STOCKS) {
        Instrument i = instruments.equity(s);
        if (i != null) a.keys.add(i.key());
      }
      lists.save(a);
      Watchlist b = new Watchlist();
      b.userId = userId;
      b.name = "Indices";
      b.position = 1;
      b.keys.addAll(DEFAULT_INDICES.stream().filter(k -> instruments.get(k) != null).toList());
      lists.save(b);
      Watchlist c = new Watchlist();
      c.userId = userId;
      c.name = "F&O";
      c.position = 2;
      lists.save(c);
    }
  }

  @Override
  public Set<String> keysNeedingQuotes() {
    return allKeys;
  }

  /**
   * Only the index tickers are always live. Watchlist rows refresh while someone is looking at them
   * (the web app asks for them), which keeps Yahoo traffic low when nobody has the page open.
   */
  private void refresh() {
    allKeys = Set.copyOf(DEFAULT_INDICES);
  }

  public List<Watchlist> all(long userId) {
    return lists.findByUserIdOrderByPositionAsc(userId);
  }

  @Transactional
  public Watchlist create(long userId, String name) {
    long count = lists.countByUserId(userId);
    if (count >= MAX_LISTS) throw new IllegalArgumentException("You can have up to " + MAX_LISTS + " watchlists");
    Watchlist w = new Watchlist();
    w.userId = userId;
    w.name = name == null || name.isBlank() ? "Watchlist " + (count + 1) : cleanName(name);
    w.position = (int) count;
    return lists.save(w);
  }

  private Watchlist mine(long userId, long id) {
    return lists.findByIdAndUserId(id, userId).orElseThrow(() -> new IllegalArgumentException("Watchlist not found"));
  }

  private static String cleanName(String name) {
    String n = name.trim();
    return n.length() > 40 ? n.substring(0, 40) : n;
  }

  @Transactional
  public Watchlist rename(long userId, long id, String name) {
    Watchlist w = mine(userId, id);
    if (name != null && !name.isBlank()) w.name = cleanName(name);
    return lists.save(w);
  }

  @Transactional
  public void delete(long userId, long id) {
    lists.delete(mine(userId, id));
  }

  @Transactional
  public Watchlist add(long userId, long id, String key) {
    Watchlist w = mine(userId, id);
    if (instruments.get(key) == null) throw new IllegalArgumentException("Unknown instrument");
    if (!w.keys.contains(key)) {
      if (w.keys.size() >= MAX_ITEMS) throw new IllegalArgumentException("A watchlist holds up to " + MAX_ITEMS + " symbols");
      w.keys.add(key);
    }
    return lists.save(w);
  }

  @Transactional
  public Watchlist remove(long userId, long id, String key) {
    Watchlist w = mine(userId, id);
    w.keys.removeIf(k -> Objects.equals(k, key));
    return lists.save(w);
  }

  @Transactional
  public Watchlist reorder(long userId, long id, List<String> keys) {
    Watchlist w = mine(userId, id);
    if (keys == null) throw new IllegalArgumentException("Send the new order of keys");
    if (new HashSet<>(keys).equals(new HashSet<>(w.keys))) {
      w.keys.clear();
      w.keys.addAll(keys);
    }
    return lists.save(w);
  }
}
