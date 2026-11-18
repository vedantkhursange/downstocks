package com.downstocks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.downstocks.options.Greeks;
import com.downstocks.scanner.AutoTrader;
import com.downstocks.scanner.ScanService;
import com.downstocks.trading.Charges;
import com.downstocks.trading.Margin;
import com.downstocks.trading.PositionService;
import com.downstocks.trading.Product;
import com.downstocks.trading.Side;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CoreLogicTest {

  private static PositionService.Book book() throws Exception {
    Constructor<PositionService.Book> c = PositionService.Book.class.getDeclaredConstructor(String.class, Product.class);
    c.setAccessible(true);
    return c.newInstance("K", Product.MIS);
  }

  @Test
  void averageCostAndRealisedPnl() throws Exception {
    PositionService.Book b = book();
    assertEquals(0, b.apply(Side.BUY, 100, 1000.9));
    assertEquals(0, b.apply(Side.BUY, 100, 1000.4));
    assertEquals(0, b.apply(Side.BUY, 200, 1002.8));
    assertEquals(400, b.net);
    assertEquals(1001.725, b.avg, 1e-9);
    // Sold 300 at 1004.95 and 100 at 1009: the SBIN trade from 5 Nov, +₹1,695 gross.
    double r1 = b.apply(Side.SELL, 300, 1004.95);
    double r2 = b.apply(Side.SELL, 100, 1009.0);
    assertEquals(1695.0, r1 + r2, 1e-6);
    assertEquals(0, b.net);
  }

  @Test
  void flipFromLongToShortOpensAtFillPrice() throws Exception {
    PositionService.Book b = book();
    b.apply(Side.BUY, 10, 100);
    double r = b.apply(Side.SELL, 15, 110);
    assertEquals(100, r, 1e-9);
    assertEquals(-5, b.net);
    assertEquals(110, b.avg, 1e-9);
  }

  @Test
  void intradayChargesLookRealistic() {
    // About ₹24 for a ₹56,750 intraday buy and ₹37 for the sell (STT on sell).
    double buy = Charges.estimate("EQ", Product.MIS, Side.BUY, 50, 1135).total();
    double sell = Charges.estimate("EQ", Product.MIS, Side.SELL, 50, 1150).total();
    assertTrue(buy > 20 && buy < 30, "buy " + buy);
    assertTrue(sell > 30 && sell < 45, "sell " + sell);
    assertTrue(Charges.estimate("EQ", Product.CNC, Side.BUY, 10, 1000).stt() > 0, "delivery has STT on buy");
  }

  @Test
  void marginModel() {
    assertEquals(20_000, Margin.required("EQ", Product.MIS, 100, 1000, 0), 1e-6);
    assertEquals(100_000, Margin.required("EQ", Product.CNC, 100, 1000, 0), 1e-6);
    assertEquals(6_500, Margin.required("CE", Product.MIS, 65, 100, 25000), 1e-6);
    assertTrue(Margin.required("CE", Product.NRML, -65, 100, 25000) > 100_000);
  }

  @Test
  void greeksAreSane() {
    Greeks.Values atmCall = Greeks.compute(true, 25000, 25000, 7.0 / 365, 200);
    assertTrue(atmCall.delta() > 0.45 && atmCall.delta() < 0.6, "delta " + atmCall.delta());
    assertTrue(atmCall.iv() > 5 && atmCall.iv() < 40, "iv " + atmCall.iv());
    assertTrue(atmCall.theta() < 0);
    Greeks.Values put = Greeks.compute(false, 25000, 25000, 7.0 / 365, 180);
    assertTrue(put.delta() < 0);
  }

  /** Builds 5-minute bars from 09:15 with a trend, a push, and a quiet box, like SBIN on 5 Nov. */
  private static List<ScanService.Bar> flagDay() {
    List<ScanService.Bar> bars = new ArrayList<>();
    LocalTime t = LocalTime.of(9, 15);
    double px = 980;
    for (int i = 0; i < 30; i++) { // slow climb
      bars.add(bar(t, px, px + 1.2, px - 0.6, px + 0.8, 150_000));
      px += 0.5;
      t = t.plusMinutes(5);
    }
    for (int i = 0; i < 4; i++) { // push on heavy volume
      bars.add(bar(t, px, px + 3.2, px - 0.3, px + 3, 420_000));
      px += 3;
      t = t.plusMinutes(5);
    }
    for (int i = 0; i < 8; i++) { // quiet box
      double o = px - 1 + (i % 2) * 0.8;
      bars.add(bar(t, o, px + 0.4, px - 2.2, o + 0.3, 110_000));
      t = t.plusMinutes(5);
    }
    return bars;
  }

  private static ScanService.Bar bar(LocalTime t, double o, double h, double l, double c, long v) {
    return new ScanService.Bar(0, "2026-11-19T" + t, o, h, l, c, v);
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

  private static ScanService.Flag findFlag(List<ScanService.Bar> bars) throws Exception {
    Method m = ScanService.class.getDeclaredMethod("findFlag", List.class, double[].class, double.class, double.class);
    m.setAccessible(true);
    double hi = bars.stream().mapToDouble(ScanService.Bar::h).max().orElseThrow();
    return (ScanService.Flag) m.invoke(null, bars, vwap(bars), hi, 0.05);
  }

  @Test
  void findsPushAndQuietBox() throws Exception {
    ScanService.Flag f = findFlag(flagDay());
    assertNotNull(f, "flag expected");
    assertTrue(f.boxBars() >= 4);
    assertTrue(f.volumeRatio() >= 3, "push volume should dwarf the box: " + f.volumeRatio());
    assertTrue(f.stop() < f.boxLow() && f.entry() > f.breakout() && f.target() > f.entry());
    double risk = f.entry() - f.stop();
    assertEquals(1.5 * risk, f.target() - f.entry(), 0.06);
    assertEquals((int) Math.floor(500 / risk), f.qtyFor500());
    assertEquals(f.quietVolume() * 2, f.triggerVolume());
  }

  @Test
  void noFlagWithoutAPush() throws Exception {
    List<ScanService.Bar> bars = new ArrayList<>();
    LocalTime t = LocalTime.of(9, 15);
    for (int i = 0; i < 40; i++) {
      bars.add(bar(t, 500, 500.4, 499.6, 500.1, 100_000));
      t = t.plusMinutes(5);
    }
    assertNull(findFlag(bars));
  }

  @Test
  void onlyClosedCandlesCount() throws Exception {
    List<ScanService.Bar> bars = flagDay();
    Method m = AutoTrader.class.getDeclaredMethod("lastClosed", List.class, LocalTime.class);
    m.setAccessible(true);
    ScanService.Bar last = bars.get(bars.size() - 1);
    LocalTime start = LocalTime.parse(last.time().substring(11, 16));
    ScanService.Bar during = (ScanService.Bar) m.invoke(null, bars, start.plusMinutes(3));
    assertEquals(bars.get(bars.size() - 2), during, "a candle still forming must not count");
    ScanService.Bar after = (ScanService.Bar) m.invoke(null, bars, start.plusMinutes(5));
    assertEquals(last, after);
  }
}
