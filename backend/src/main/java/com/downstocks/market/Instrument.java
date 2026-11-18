package com.downstocks.market;

/**
 * One tradable or index instrument from the Upstox instruments master.
 *
 * @param type EQ, INDEX, FUT, CE or PE
 * @param tick tick size in rupees
 * @param expiry expiry as epoch milliseconds, or 0 for cash instruments
 */
public record Instrument(
    String key,
    String symbol,
    String name,
    String segment,
    String type,
    int lotSize,
    double tick,
    long expiry,
    double strike,
    String underlying,
    String underlyingKey) {

  public boolean isDerivative() {
    return segment.endsWith("_FO");
  }

  public boolean isOption() {
    return "CE".equals(type) || "PE".equals(type);
  }

  public boolean isIndex() {
    return "INDEX".equals(type);
  }

  /** Yahoo Finance symbol for cash and index instruments, or null when Yahoo has no data. */
  public String yahooSymbol() {
    if ("EQ".equals(type)) return symbol + ".NS";
    return switch (key) {
      case "NSE_INDEX|Nifty 50" -> "^NSEI";
      case "NSE_INDEX|Nifty Bank" -> "^NSEBANK";
      case "NSE_INDEX|Nifty Fin Service" -> "NIFTY_FIN_SERVICE.NS";
      case "NSE_INDEX|India VIX" -> "^INDIAVIX";
      case "BSE_INDEX|SENSEX" -> "^BSESN";
      default -> null;
    };
  }
}
