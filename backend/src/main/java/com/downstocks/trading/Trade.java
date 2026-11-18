package com.downstocks.trading;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;
import java.time.LocalDate;

/** One fill of a paper order. */
@Entity
public class Trade {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public Long orderId;
  public Instant time;
  public LocalDate tradeDate;
  public String instrumentKey;
  public String symbol;
  public String instrumentType;

  @Enumerated(EnumType.STRING)
  public Side side;

  @Enumerated(EnumType.STRING)
  public Product product;

  public int qty;
  public double price;
  public double charges;

  /** Profit or loss booked by this fill when it reduced an open position. */
  public double realisedPnl;

  public String groupId;
  public String tag;
}
