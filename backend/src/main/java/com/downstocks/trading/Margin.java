package com.downstocks.trading;

/** Simplified margin model: how much of a position's value is blocked from available funds. */
public final class Margin {
  private Margin() {}

  /**
   * Margin for holding {@code qty} (signed: positive long, negative short) at {@code price}.
   * Delivery and long options are paid in full, so they block their whole value.
   */
  public static double required(String instrumentType, Product product, int qty, double price, double strike) {
    double value = Math.abs(qty) * price;
    boolean intraday = product == Product.MIS;
    return switch (instrumentType) {
      case "FUT" -> value * (intraday ? 0.06 : 0.12);
      case "CE", "PE" -> qty > 0 ? value : Math.abs(qty) * Math.max(strike, price) * (intraday ? 0.08 : 0.12);
      default -> product == Product.CNC ? value : value * 0.20;
    };
  }

  /** Leverage shown in the order panel. */
  public static String leverageLabel(String instrumentType, Product product) {
    if ("FUT".equals(instrumentType)) return product == Product.MIS ? "~16x" : "~8x";
    if ("CE".equals(instrumentType) || "PE".equals(instrumentType)) return "1x (buy) / margin (sell)";
    return product == Product.MIS ? "5x" : "1x";
  }
}
