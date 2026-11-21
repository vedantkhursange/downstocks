package com.downstocks.coach;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.downstocks.trading.OrderStatus;
import com.downstocks.trading.OrderType;
import com.downstocks.trading.PaperOrder;
import com.downstocks.trading.Product;
import com.downstocks.trading.Side;
import com.downstocks.trading.Trade;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CoachTest {
  static final LocalDate DAY = LocalDate.of(2026, 11, 20);
  long ids = 1;

  Trade fill(String hhmm, Side side, int qty, double price, double realised) {
    Trade t = new Trade();
    t.id = ids++;
    t.time = LocalDateTime.of(DAY, java.time.LocalTime.parse(hhmm)).atZone(ZoneId.of("Asia/Kolkata")).toInstant();
    t.tradeDate = DAY;
    t.instrumentKey = "NSE_EQ|RELIANCE";
    t.symbol = "RELIANCE";
    t.product = Product.MIS;
    t.side = side;
    t.qty = qty;
    t.price = price;
    t.realisedPnl = realised;
    t.charges = 0;
    return t;
  }

  @Test
  void findsMistakesAndGoodHabits() {
    List<Trade> fills = new ArrayList<>();
    fills.add(fill("10:00", Side.BUY, 10, 100, 0));
    fills.add(fill("10:30", Side.SELL, 10, 95, -50));      // loss, no stop
    fills.add(fill("10:35", Side.BUY, 20, 96, 0));         // straight back in, bigger: revenge
    fills.add(fill("11:00", Side.SELL, 20, 100, 80));      // +80 with a stop at 94 → 2R
    PaperOrder stop = new PaperOrder();
    stop.instrumentKey = "NSE_EQ|RELIANCE";
    stop.side = Side.SELL;
    stop.orderType = OrderType.SL;
    stop.triggerPrice = 94;
    stop.status = OrderStatus.CANCELLED;
    stop.createdAt = fills.get(2).time;
    stop.updatedAt = fills.get(3).time;

    List<Coach.Trip> trips = Coach.trips(fills, List.of(stop), 100000);
    assertEquals(2, trips.size());
    Coach.Trip first = trips.get(0), second = trips.get(1);
    assertFalse(first.stopUsed);
    assertTrue(second.stopUsed);
    assertEquals(2.0, second.rMultiple);

    Coach.Report r = Coach.review(trips, 100000, 0);
    assertTrue(has(first, "NO_STOP"));
    assertTrue(has(second, "REVENGE"));
    assertTrue(has(second, "GOOD_RR"));
    assertEquals(2, r.trades());
    assertEquals(30.0, r.net());
    assertEquals(50.0, r.winRate());
    assertEquals(50, r.stopUsedPct());
    assertNotNull(r.grade());
    assertTrue(r.lessons().stream().anyMatch(l -> l.code().equals("NO_STOP")));
    assertTrue(r.lessons().stream().anyMatch(l -> l.code().equals("REVENGE")));
    assertEquals(2, r.equity().size());
  }

  @Test
  void splitsAnOrderThatReversesThePosition() {
    List<Trade> fills = new ArrayList<>();
    fills.add(fill("10:00", Side.BUY, 10, 100, 0));
    fills.add(fill("10:10", Side.SELL, 15, 105, 50));   // closes the long (+50) and opens a short of 5
    fills.add(fill("10:20", Side.BUY, 5, 104, 5));      // closes the short (+5)
    List<Coach.Trip> trips = Coach.trips(fills, List.of(), 100000);
    assertEquals(2, trips.size());
    assertEquals("LONG", trips.get(0).direction);
    assertEquals(10, trips.get(0).maxQty);
    assertEquals("SHORT", trips.get(1).direction);
    assertEquals(5, trips.get(1).maxQty);
    assertEquals(5.0, trips.get(1).net);
  }

  @Test
  void emptyHistoryGivesAFriendlyReport() {
    Coach.Report r = Coach.review(List.of(), 100000, 0);
    assertEquals(0, r.trades());
    assertEquals("–", r.grade());
  }

  static boolean has(Coach.Trip t, String code) {
    return t.flags.stream().anyMatch(f -> f.code().equals(code));
  }
}
