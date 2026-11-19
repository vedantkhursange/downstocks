package com.downstocks.admin;

import com.downstocks.auth.AuthService;
import com.downstocks.market.QuoteService;
import com.downstocks.trading.OrderService;
import com.downstocks.trading.Repos;
import com.downstocks.user.AuditLog;
import com.downstocks.user.CurrentUser;
import com.downstocks.user.Identity;
import com.downstocks.user.User;
import com.downstocks.user.UserRepos;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin-only (the auth filter checks the role): sign-up numbers, user list, disable, reset funds. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {
  private final UserRepos.Users users;
  private final UserRepos.Identities identities;
  private final Repos.Orders orders;
  private final OrderService orderService;
  private final AuthService auth;
  private final AuditLog audit;
  private final QuoteService quotes;

  public AdminController(UserRepos.Users users, UserRepos.Identities identities, Repos.Orders orders,
      OrderService orderService, AuthService auth, AuditLog audit, QuoteService quotes) {
    this.users = users;
    this.identities = identities;
    this.orders = orders;
    this.orderService = orderService;
    this.auth = auth;
    this.audit = audit;
    this.quotes = quotes;
  }

  @GetMapping("/stats")
  public Map<String, Object> stats() {
    Instant now = Instant.now();
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("users", users.count());
    m.put("signupsToday", users.countByCreatedAtAfter(now.minus(Duration.ofDays(1))));
    m.put("signups7d", users.countByCreatedAtAfter(now.minus(Duration.ofDays(7))));
    m.put("active24h", users.countByLastLoginAtAfter(now.minus(Duration.ofDays(1))));
    m.put("active7d", users.countByLastLoginAtAfter(now.minus(Duration.ofDays(7))));
    m.put("orders24h", orders.countByCreatedAtAfter(now.minus(Duration.ofDays(1))));
    m.put("quotesCached", quotes.cachedCount());
    return m;
  }

  /** The newest 200 users. Contacts are masked; admins never see passwords (only hashes exist). */
  @GetMapping("/users")
  public List<Map<String, Object>> list() {
    List<User> list = users.findTop200ByOrderByIdDesc();
    Map<Long, List<Identity>> ids = new LinkedHashMap<>();
    for (Identity i : identities.findByUserIdIn(list.stream().map(u -> u.id).toList())) {
      ids.computeIfAbsent(i.userId, k -> new ArrayList<>()).add(i);
    }
    List<Map<String, Object>> out = new ArrayList<>();
    for (User u : list) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", u.id);
      m.put("name", u.displayName);
      m.put("role", u.role);
      m.put("status", u.status);
      m.put("createdAt", u.createdAt);
      m.put("lastLoginAt", u.lastLoginAt);
      m.put("contacts", ids.getOrDefault(u.id, List.of()).stream()
          .map(i -> new Identity.Contact(i.type, i.value).masked()).toList());
      out.add(m);
    }
    return out;
  }

  public record StatusChange(boolean disabled) {}

  @PostMapping("/users/{id}/status")
  public Map<String, Object> setStatus(@PathVariable long id, @RequestBody StatusChange r) {
    if (id == CurrentUser.id()) throw new IllegalArgumentException("You can't disable your own account");
    User u = users.findById(id).orElseThrow(() -> new IllegalArgumentException("User not found"));
    u.status = r.disabled() ? User.Status.DISABLED : User.Status.ACTIVE;
    users.save(u);
    if (r.disabled()) auth.logoutEverywhere(id);
    audit.log(id, r.disabled() ? "DISABLED_BY_ADMIN" : "ENABLED_BY_ADMIN", "admin " + CurrentUser.id());
    return Map.of("ok", true, "status", u.status);
  }

  @PostMapping("/users/{id}/reset-funds")
  public OrderService.FundsView resetFunds(@PathVariable long id) {
    OrderService.FundsView f = orderService.resetFunds(id);
    audit.log(id, "FUNDS_RESET_BY_ADMIN", "admin " + CurrentUser.id());
    return f;
  }
}
