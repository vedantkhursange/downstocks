package com.downstocks.journal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;
import java.time.LocalDate;

/** One planned trade and how it went. */
@Entity
public class JournalEntry {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  /** Owner of this row. Every query is scoped to it. */
  @com.fasterxml.jackson.annotation.JsonIgnore
  public Long userId;

  public Instant createdAt;
  public LocalDate tradeDate;
  public String groupId;
  public String instrumentKey;
  public String symbol;
  public String side;

  /** Setup name, for example "Flag breakout". */
  public String setup;

  @Column(length = 4000)
  public String plan;

  public double entry;
  public double stop;
  public double target;
  public int qty;
  public double plannedRisk;

  /** PLANNED, OPEN, CLOSED or SKIPPED. */
  public String status;

  public double pnl;
  public double charges;
  public double rMultiple;
  public Boolean rulesFollowed;

  @Column(length = 4000)
  public String notes;
}
