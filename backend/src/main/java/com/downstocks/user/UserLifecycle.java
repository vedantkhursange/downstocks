package com.downstocks.user;

import com.downstocks.market.WatchlistService;
import com.downstocks.trading.OrderService;
import java.time.Instant;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates accounts (with starting virtual funds and default watchlists), adds logins, deletes accounts. */
@Service
public class UserLifecycle {
  private final UserRepos.Users users;
  private final UserRepos.Identities identities;
  private final OrderService orders;
  private final WatchlistService watchlists;
  private final AuditLog audit;

  public UserLifecycle(UserRepos.Users users, UserRepos.Identities identities, OrderService orders,
      WatchlistService watchlists, AuditLog audit) {
    this.users = users;
    this.identities = identities;
    this.orders = orders;
    this.watchlists = watchlists;
    this.audit = audit;
  }

  @Transactional
  public User create(Identity.Contact contact, String name, String passwordHash, boolean admin) {
    if (identities.findByTypeAndValue(contact.type(), contact.value()).isPresent()) {
      throw new IllegalArgumentException("An account with that " + label(contact) + " already exists. Log in instead.");
    }
    User u = new User();
    u.displayName = name;
    u.passwordHash = passwordHash;
    u.role = admin ? User.Role.ADMIN : User.Role.USER;
    u.createdAt = Instant.now();
    u.termsAcceptedAt = u.createdAt;
    users.save(u);
    Identity i = new Identity();
    i.userId = u.id;
    i.type = contact.type();
    i.value = contact.value();
    i.verifiedAt = Instant.now();
    try {
      identities.saveAndFlush(i);
    } catch (DataIntegrityViolationException e) {
      throw new IllegalArgumentException("An account with that " + label(contact) + " already exists. Log in instead.");
    }
    orders.openAccount(u.id);
    watchlists.seedFor(u.id);
    audit.log(u.id, "SIGNUP", contact.masked());
    return u;
  }

  @Transactional
  public void addIdentity(long userId, Identity.Contact contact) {
    for (Identity old : identities.findByUserId(userId)) {
      if (old.type == contact.type()) identities.delete(old); // one email and one phone per account
    }
    identities.flush();
    Identity i = new Identity();
    i.userId = userId;
    i.type = contact.type();
    i.value = contact.value();
    i.verifiedAt = Instant.now();
    try {
      identities.saveAndFlush(i);
    } catch (DataIntegrityViolationException e) {
      throw new IllegalArgumentException("That " + label(contact) + " is already in use");
    }
    audit.log(userId, "CONTACT_CHANGED", contact.masked());
  }

  @Transactional
  public void touchLogin(long userId) {
    users.findById(userId).ifPresent(u -> {
      u.lastLoginAt = Instant.now();
      users.save(u);
    });
    audit.log(userId, "LOGIN", null);
  }

  /** Deletes the user; the database removes all their orders, trades, funds, journal and so on (ON DELETE CASCADE). */
  @Transactional
  public void delete(long userId) {
    users.deleteById(userId);
    users.flush();
    orders.forgetUser(userId);
  }

  private static String label(Identity.Contact c) {
    return c.type() == Identity.Type.EMAIL ? "email" : "mobile number";
  }
}
