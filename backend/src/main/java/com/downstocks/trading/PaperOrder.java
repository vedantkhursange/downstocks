package com.downstocks.trading;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

/** A simulated order. Entities in DownStocks use public fields to stay short; JPA and Jackson both read them. */
@Entity
@Table(name = "paper_order")
public class PaperOrder {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  /** Owner of this row. Every query is scoped to it. */
  @com.fasterxml.jackson.annotation.JsonIgnore
  public Long userId;

  public Instant createdAt;
  public Instant updatedAt;
  public LocalDate tradeDate;

  public String instrumentKey;
  public String symbol;
  public String instrumentType;
  public int lotSize = 1;

  @Enumerated(EnumType.STRING)
  public Side side;

  @Enumerated(EnumType.STRING)
  public Product product;

  @Enumerated(EnumType.STRING)
  public OrderType orderType;

  @Enumerated(EnumType.STRING)
  public OrderStatus status;

  public int qty;
  public double price;
  public double triggerPrice;
  public int filledQty;
  public double avgPrice;
  public String message;

  /** After-market order: waits for the next session instead of being rejected. */
  public boolean amo;

  /** Stop and target to place automatically once this entry fills (0 = none). */
  public double stopLoss;
  public double target;

  /** Orders in the same group cancel each other: when one exit fills, the rest are cancelled. */
  public String groupId;

  /** ENTRY, STOP, TARGET, EXIT, SQUAREOFF or MANUAL. */
  public String tag;

  /** Whether the engine has looked at this order once (a marketable limit fills at LTP on first look). */
  public boolean seen;

  public boolean isWorking() {
    return status == OrderStatus.OPEN || status == OrderStatus.TRIGGER_PENDING;
  }
}
