package com.downstocks.journal;

import com.downstocks.market.MarketHours;
import com.downstocks.trading.OrderRequest;
import com.downstocks.trading.PaperOrder;
import com.downstocks.trading.Repos;
import com.downstocks.trading.Side;
import com.downstocks.trading.Trade;
import com.downstocks.trading.TradeListener;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;

/** Opens a journal entry for every bracket order and settles it when the position closes. */
@Service
public class JournalService implements TradeListener {
  public interface Entries extends JpaRepository<JournalEntry, Long> {
    List<JournalEntry> findByUserIdOrderByIdDesc(Long userId);

    List<JournalEntry> findByUserId(Long userId);

    java.util.Optional<JournalEntry> findByIdAndUserId(Long id, Long userId);

    JournalEntry findFirstByGroupId(String groupId);
  }

  /** Progress toward the real-money checklist. */
  public record Stats(
      int planned, int taken, int closed, int wins, int losses, int skipped, double winRate, double avgR,
      double netPnl, double totalCharges, double rulesFollowedPct, int target, boolean ready) {}

  private static final int TARGET_TRADES = 30;

  private final Entries entries;
  private final Repos.Trades trades;
  private final MarketHours hours;

  public JournalService(Entries entries, Repos.Trades trades, MarketHours hours) {
    this.entries = entries;
    this.trades = trades;
    this.hours = hours;
  }

  @Override
  public void onBracketPlaced(PaperOrder entry, OrderRequest r) {
    JournalEntry j = new JournalEntry();
    j.userId = entry.userId;
    j.createdAt = Instant.now();
    j.tradeDate = entry.tradeDate;
    j.groupId = entry.groupId;
    j.instrumentKey = entry.instrumentKey;
    j.symbol = entry.symbol;
    j.side = entry.side.name();
    j.setup = r.setup() == null || r.setup().isBlank() ? "Bracket order" : r.setup();
    j.plan = r.plan();
    j.entry = entry.price > 0 ? entry.price : entry.triggerPrice;
    j.stop = entry.stopLoss;
    j.target = entry.target;
    j.qty = entry.qty;
    j.plannedRisk = j.entry > 0 && j.stop > 0 ? Math.abs(j.entry - j.stop) * j.qty : 0;
    j.status = "PLANNED";
    entries.save(j);
  }

  @Override
  public void onTrade(Trade trade, PaperOrder order, int netAfter) {
    if (trade.groupId == null) return;
    JournalEntry j = entries.findFirstByGroupId(trade.groupId);
    if (j == null) return;
    if ("ENTRY".equals(trade.tag)) {
      j.status = "OPEN";
      j.entry = trade.price;
      double risk = j.stop > 0 ? Math.abs(trade.price - j.stop) * trade.qty : 0;
      j.plannedRisk = Math.round(risk * 100.0) / 100.0;
    }
    double pnl = 0, charges = 0;
    for (Trade t : trades.findByGroupIdOrderByIdAsc(trade.groupId)) {
      pnl += t.realisedPnl;
      charges += t.charges;
    }
    j.pnl = Math.round((pnl - charges) * 100.0) / 100.0;
    j.charges = Math.round(charges * 100.0) / 100.0;
    if (netAfter == 0 && !"ENTRY".equals(trade.tag)) {
      j.status = "CLOSED";
      j.rMultiple = j.plannedRisk > 0 ? Math.round(pnl / j.plannedRisk * 100.0) / 100.0 : 0;
    }
    entries.save(j);
  }

  public List<JournalEntry> list(long userId) {
    return entries.findByUserIdOrderByIdDesc(userId);
  }

  public JournalEntry update(long userId, long id, JournalEntry patch) {
    JournalEntry j = entries.findByIdAndUserId(id, userId).orElseThrow(() -> new IllegalArgumentException("Journal entry not found"));
    if (patch.notes != null) j.notes = limit(patch.notes, 4000);
    if (patch.rulesFollowed != null) j.rulesFollowed = patch.rulesFollowed;
    if (patch.setup != null) j.setup = limit(patch.setup, 200);
    if (patch.plan != null) j.plan = limit(patch.plan, 4000);
    if (patch.status != null && List.of("PLANNED", "SKIPPED").contains(patch.status) && !"CLOSED".equals(j.status)) {
      j.status = patch.status;
    }
    return entries.save(j);
  }

  /** A plan written down but not traded, such as a breakout that never triggered. */
  public JournalEntry addSkipped(long userId, JournalEntry e) {
    e.id = null;
    e.userId = userId;
    e.groupId = null;
    e.plan = limit(e.plan, 4000);
    e.notes = limit(e.notes, 4000);
    e.setup = limit(e.setup, 200);
    e.createdAt = Instant.now();
    if (e.tradeDate == null) e.tradeDate = hours.today();
    e.status = "SKIPPED";
    if (e.side == null) e.side = Side.BUY.name();
    return entries.save(e);
  }

  public Stats stats(long userId) {
    List<JournalEntry> all = entries.findByUserId(userId);
    int closed = 0, wins = 0, losses = 0, skipped = 0, taken = 0, ruled = 0, ruledYes = 0;
    double rSum = 0, net = 0, charges = 0;
    for (JournalEntry j : all) {
      if ("SKIPPED".equals(j.status)) skipped++;
      if ("OPEN".equals(j.status) || "CLOSED".equals(j.status)) taken++;
      if ("CLOSED".equals(j.status)) {
        closed++;
        if (j.pnl > 0) wins++;
        else losses++;
        rSum += j.rMultiple;
        net += j.pnl;
        charges += j.charges;
      }
      if (j.rulesFollowed != null) {
        ruled++;
        if (j.rulesFollowed) ruledYes++;
      }
    }
    double winRate = closed == 0 ? 0 : wins * 100.0 / closed;
    double avgR = closed == 0 ? 0 : rSum / closed;
    double rulePct = ruled == 0 ? 0 : ruledYes * 100.0 / ruled;
    boolean ready = closed >= TARGET_TRADES && net > 0 && rulePct >= 90 && losses > 0;
    return new Stats(all.size(), taken, closed, wins, losses, skipped, round(winRate), round(avgR), round(net),
        round(charges), round(rulePct), TARGET_TRADES, ready);
  }

  private static String limit(String s, int max) {
    return s == null || s.length() <= max ? s : s.substring(0, max);
  }

  private static double round(double v) {
    return Math.round(v * 100.0) / 100.0;
  }
}
