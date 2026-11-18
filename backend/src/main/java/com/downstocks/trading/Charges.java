package com.downstocks.trading;

/**
 * Estimated Indian brokerage and statutory charges for one fill. Rates follow typical discount-broker
 * pricing; they are estimates for practice, not a contract note.
 */
public final class Charges {
  private Charges() {}

  public record Breakdown(double brokerage, double stt, double exchange, double sebi, double stamp, double gst) {
    public double total() {
      return round(brokerage + stt + exchange + sebi + stamp + gst);
    }
  }

  public static Breakdown estimate(String instrumentType, Product product, Side side, int qty, double price) {
    double value = qty * price;
    boolean buy = side == Side.BUY;
    double brokerage, stt, exchange, stamp;
    switch (instrumentType) {
      case "CE", "PE" -> {
        brokerage = 20;
        stt = buy ? 0 : value * 0.001;
        exchange = value * 0.0003503;
        stamp = buy ? value * 0.00003 : 0;
      }
      case "FUT" -> {
        brokerage = Math.min(20, value * 0.0003);
        stt = buy ? 0 : value * 0.0002;
        exchange = value * 0.0000173;
        stamp = buy ? value * 0.00002 : 0;
      }
      default -> {
        if (product == Product.CNC) {
          brokerage = Math.min(20, value * 0.001);
          stt = value * 0.001;
          stamp = buy ? value * 0.00015 : 0;
        } else {
          brokerage = Math.min(20, value * 0.0003);
          stt = buy ? 0 : value * 0.00025;
          stamp = buy ? value * 0.00003 : 0;
        }
        exchange = value * 0.0000297;
      }
    }
    double sebi = value * 0.000001;
    double gst = (brokerage + exchange + sebi) * 0.18;
    return new Breakdown(round(brokerage), round(stt), round(exchange), round(sebi), round(stamp), round(gst));
  }

  static double round(double v) {
    return Math.round(v * 100.0) / 100.0;
  }
}
