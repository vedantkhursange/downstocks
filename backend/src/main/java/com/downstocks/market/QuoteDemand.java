package com.downstocks.market;

import java.util.Set;

/** Something that always needs live prices, such as watchlists, open orders or positions. */
public interface QuoteDemand {
  Set<String> keysNeedingQuotes();
}
