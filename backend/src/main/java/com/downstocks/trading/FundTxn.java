package com.downstocks.trading;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;

/** A virtual deposit or withdrawal. */
@Entity
public class FundTxn {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  /** Owner of this row. Every query is scoped to it. */
  @com.fasterxml.jackson.annotation.JsonIgnore
  public Long userId;

  public Instant time;

  /** OPENING, ADD or WITHDRAW. */
  public String kind;

  public double amount;
  public double balanceAfter;
  public String note;
}
