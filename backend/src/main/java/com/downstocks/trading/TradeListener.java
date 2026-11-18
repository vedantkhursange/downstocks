package com.downstocks.trading;

/** Notified after every fill, inside the order lock. */
public interface TradeListener {
  void onTrade(Trade trade, PaperOrder order, int netAfter);

  /** Called when a bracket entry is placed, so a journal entry can be opened. */
  default void onBracketPlaced(PaperOrder entry, OrderRequest request) {}
}
