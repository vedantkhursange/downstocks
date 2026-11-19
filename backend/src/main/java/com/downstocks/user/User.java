package com.downstocks.user;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A person with a DownStocks login. Their email and phone live in {@link Identity}. */
@Entity
@Table(name = "users")
public class User {
  public enum Role { USER, ADMIN }

  public enum Status { ACTIVE, DISABLED }

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public String displayName;

  /** BCrypt hash, or null for people who only log in with a one-time code. */
  public String passwordHash;

  @Enumerated(EnumType.STRING)
  public Role role = Role.USER;

  @Enumerated(EnumType.STRING)
  public Status status = Status.ACTIVE;

  public Instant createdAt;
  public Instant lastLoginAt;
  public Instant termsAcceptedAt;

  public boolean isAdmin() {
    return role == Role.ADMIN;
  }
}
