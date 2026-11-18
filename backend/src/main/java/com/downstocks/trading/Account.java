package com.downstocks.trading;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;

/** The single paper-trading account. Cash moves with realised P&L, charges and delivery buys and sells. */
@Entity
public class Account {
  public static final long ID = 1;

  @Id
  public Long id = ID;

  public double cash;
  public double totalAdded;
  public Instant createdAt;
}
