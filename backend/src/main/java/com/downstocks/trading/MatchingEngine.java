package com.downstocks.trading;

import com.downstocks.market.MarketHours;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Drives order matching and the end-of-day jobs. */
@Component
public class MatchingEngine {
  private static final Logger log = LoggerFactory.getLogger(MatchingEngine.class);
  private final OrderService orders;
  private final MarketHours hours;

  public MatchingEngine(OrderService orders, MarketHours hours) {
    this.orders = orders;
    this.hours = hours;
  }

  @Scheduled(fixedDelayString = "${downstocks.engine-interval-ms:1000}", initialDelay = 5000)
  void match() {
    if (!hours.isOpen()) return;
    try {
      orders.matchAll();
    } catch (Exception e) {
      log.warn("Matching failed: {}", e.getMessage(), e);
    }
  }

  @Scheduled(fixedDelay = 20_000, initialDelay = 10_000)
  void endOfDay() {
    try {
      orders.endOfDayChecks();
    } catch (Exception e) {
      log.warn("End-of-day check failed: {}", e.getMessage(), e);
    }
  }
}
