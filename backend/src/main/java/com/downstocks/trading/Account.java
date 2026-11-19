package com.downstocks.trading;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import java.time.Instant;

/** A user's paper-trading account; one per user, keyed by the user's id. Cash moves with P&L, charges and delivery trades. */
@Entity
public class Account {
  @Id
  public Long userId;

  public double cash;
  public double totalAdded;
  public Instant createdAt;

  /** Optimistic lock: two updates to the same account can never silently overwrite each other. */
  @Version
  public long version;
}
