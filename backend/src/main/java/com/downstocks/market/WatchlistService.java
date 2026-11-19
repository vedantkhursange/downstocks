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

  @Entity
  public static class Watchlist {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public String name;
    public int position;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "watchlist_item")
    @OrderColumn(name = "idx")
    @Column(name = "instrument_key")
    public List<String> keys = new ArrayList<>();
  }

  public interface Lists extends JpaRepository<Watchlist, Long> {
    List<Watchlist> findAllByOrderByPositionAsc();
  }

  private static final List<String> DEFAULT_STOCKS = List.of(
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
  @Transactional
  void seed() {
    if (lists.count() == 0) {
      Watchlist a = new Watchlist();
      a.name = "Practice";
      a.position = 0;
      for (String s : DEFAULT_STOCKS) {
        Instrument i = instruments.equity(s);
        if (i != null) a.keys.add(i.key());
      }
      lists.save(a);
      Watchlist b = new Watchlist();
      b.name = "Indices";
      b.position = 1;
      b.keys.addAll(DEFAULT_INDICES.stream().filter(k -> instruments.get(k) != null).toList());
      lists.save(b);
      Watchlist c = new Watchlist();
      c.name = "F&O";
      c.position = 2;
      lists.save(c);
    }
    refresh();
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

  public List<Watchlist> all() {
    return lists.findAllByOrderByPositionAsc();
  }

  @Transactional
  public Watchlist create(String name) {
    Watchlist w = new Watchlist();
    w.name = name == null || name.isBlank() ? "Watchlist " + (lists.count() + 1) : name.trim();
    w.position = (int) lists.count();
    return lists.save(w);
  }

  @Transactional
  public Watchlist rename(long id, String name) {
    Watchlist w = lists.findById(id).orElseThrow(() -> new IllegalArgumentException("Watchlist not found"));
    if (name != null && !name.isBlank()) w.name = name.trim();
    return lists.save(w);
  }

  @Transactional
  public void delete(long id) {
    lists.deleteById(id);
    refresh();
  }

  @Transactional
  public Watchlist add(long id, String key) {
    Watchlist w = lists.findById(id).orElseThrow(() -> new IllegalArgumentException("Watchlist not found"));
    if (instruments.get(key) == null) throw new IllegalArgumentException("Unknown instrument");
    if (!w.keys.contains(key)) {
      if (w.keys.size() >= MAX_ITEMS) throw new IllegalArgumentException("A watchlist holds up to " + MAX_ITEMS + " symbols");
      w.keys.add(key);
    }
    Watchlist saved = lists.save(w);
    refresh();
    return saved;
  }

  @Transactional
  public Watchlist remove(long id, String key) {
    Watchlist w = lists.findById(id).orElseThrow(() -> new IllegalArgumentException("Watchlist not found"));
    w.keys.removeIf(k -> Objects.equals(k, key));
    Watchlist saved = lists.save(w);
    refresh();
    return saved;
  }

  @Transactional
  public Watchlist reorder(long id, List<String> keys) {
    Watchlist w = lists.findById(id).orElseThrow(() -> new IllegalArgumentException("Watchlist not found"));
    if (new HashSet<>(keys).equals(new HashSet<>(w.keys))) {
      w.keys.clear();
      w.keys.addAll(keys);
    }
    return lists.save(w);
  }
}
