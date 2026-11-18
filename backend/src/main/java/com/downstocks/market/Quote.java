package com.downstocks.market;

/** Latest price snapshot for one instrument. Times are epoch milliseconds. */
public record Quote(
    String key,
    double ltp,
    double prevClose,
    double open,
    double high,
    double low,
    long volume,
    long oi,
    long updated,
    String source) {

  public double change() {
    return prevClose > 0 ? ltp - prevClose : 0;
  }

  public double changePct() {
    return prevClose > 0 ? (ltp - prevClose) / prevClose * 100 : 0;
  }

  public boolean fresh(long maxAgeMs) {
    return System.currentTimeMillis() - updated <= maxAgeMs;
  }
}
