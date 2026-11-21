package com.downstocks.auth;

import com.downstocks.user.Identity;
import com.downstocks.user.User;
import com.downstocks.user.UserLifecycle;
import com.downstocks.user.UserRepos;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sign-up and login with a one-time code (email or phone) or with email/phone + password, and the
 * 30-day sessions that follow. Session tokens are stored only as SHA-256 hashes.
 */
@Service
public class AuthService {
  public static final Duration TTL = Duration.ofDays(30);
  private static final long CACHE_MS = 30_000;

  @Entity(name = "SessionToken")
  @Table(name = "session_token")
  public static class SessionToken {
    @Id
    public String tokenHash;

    public Long userId;
    public Instant createdAt;
    public Instant expiresAt;
    public String userAgent;
    public String ip;
  }

  public interface Sessions extends JpaRepository<SessionToken, String> {
    @Modifying
    @Query("delete from SessionToken s where s.userId = ?1")
    int deleteByUser(Long userId);

    @Modifying
    @Query("delete from SessionToken s where s.expiresAt < ?1")
    int deleteExpired(Instant t);
  }

  /** Who a session belongs to. */
  public record Principal(long userId, User.Role role) {}

  /** Outcome of entering a code: logged in, or a new person who still needs to give their name. */
  public record CodeResult(boolean needsProfile, String token, User user) {}

  private record Cached(Principal p, long until) {}

  private final Sessions sessions;
  private final UserRepos.Users users;
  private final UserRepos.Identities identities;
  private final OtpService otp;
  private final RateLimiter limiter;
  private final UserLifecycle lifecycle;
  private final String inviteCode;
  private final Set<String> adminEmails;
  private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(11);
  private final SecureRandom random = new SecureRandom();
  private final Map<String, Cached> cache = new ConcurrentHashMap<>();
  /** Spends the same BCrypt time when an account doesn't exist, so timing doesn't reveal who signed up. */
  private final String dummyHash = bcrypt.encode("not-a-real-password");

  public AuthService(Sessions sessions, UserRepos.Users users, UserRepos.Identities identities, OtpService otp,
      RateLimiter limiter, UserLifecycle lifecycle, @Value("${downstocks.auth.invite-code:}") String inviteCode,
      @Value("${downstocks.auth.admin-emails:}") String adminEmails) {
    this.sessions = sessions;
    this.users = users;
    this.identities = identities;
    this.otp = otp;
    this.limiter = limiter;
    this.lifecycle = lifecycle;
    this.inviteCode = inviteCode.trim();
    this.adminEmails = Arrays.stream(adminEmails.split(",")).map(s -> s.trim().toLowerCase()).filter(s -> !s.isEmpty())
        .collect(Collectors.toSet());
  }

  public boolean inviteRequired() {
    return !inviteCode.isEmpty();
  }

  // ---------------------------------------------------------------- one-time codes

  public Identity.Contact sendCode(String raw, String ip) {
    Identity.Contact c = Identity.parse(raw);
    if (c.type() == Identity.Type.PHONE) throw new IllegalArgumentException("Please enter your email address.");
    otp.issue(c, OtpService.Purpose.LOGIN, null, ip);
    return c;
  }

  /**
   * Checks the code. An existing account is logged in. A new email or phone gets an account when
   * name and terms are given; otherwise the answer asks for them and the code stays valid.
   */
  public CodeResult verifyCode(String raw, String code, String name, String password, boolean acceptTerms,
      String invite, String ip, String userAgent) {
    Identity.Contact c = Identity.parse(raw);
    limiter.check("verify-ip:" + ip, 30, 900_000, "Too many attempts. Try again in 15 minutes.");
    Optional<Identity> existing = identities.findByTypeAndValue(c.type(), c.value());
    if (existing.isPresent()) {
      otp.check(c, OtpService.Purpose.LOGIN, code, true);
      User u = users.findById(existing.get().userId).orElseThrow();
      return new CodeResult(false, startSession(u, ip, userAgent), u);
    }
    boolean profileGiven = name != null && !name.isBlank();
    otp.check(c, OtpService.Purpose.LOGIN, code, false);
    if (!profileGiven) return new CodeResult(true, null, null);
    if (!acceptTerms) throw new IllegalArgumentException("Please accept the Terms and the paper-trading notice to continue.");
    if (!inviteOk(invite)) throw new IllegalArgumentException("DownStocks is invite-only for now. Check your invite code.");
    String hash = password == null || password.isEmpty() ? null : bcrypt.encode(checkPassword(password));
    String cleanName = cleanName(name);
    otp.check(c, OtpService.Purpose.LOGIN, code, true);
    boolean admin = c.type() == Identity.Type.EMAIL && adminEmails.contains(c.value());
    User u = lifecycle.create(c, cleanName, hash, admin);
    return new CodeResult(false, startSession(u, ip, userAgent), u);
  }

  /**
   * Mobile login: Firebase has already checked the SMS code; {@code phone} is the number it verified.
   * Same rules as {@link #verifyCode}: an existing account logs in, a new number needs name and terms.
   */
  public CodeResult verifyPhone(String phone, String name, boolean acceptTerms, String invite, String ip, String userAgent) {
    return verifiedLogin(indianMobile(phone), name, acceptTerms, invite, ip, userAgent, false);
  }

  /** "Sign in with Google" or Facebook: the provider has confirmed the email, so no code is needed. */
  public CodeResult verifyGoogle(String email, String name, boolean acceptTerms, String invite, String ip, String userAgent,
      boolean emailVerified) {
    Identity.Contact c = Identity.parse(email);
    if (c.type() != Identity.Type.EMAIL) throw new IllegalArgumentException("No email address was shared.");
    return verifiedLogin(c, name, acceptTerms, invite, ip, userAgent, emailVerified);
  }

  /** Admin rights only come with an email the provider (or our own code) has verified. */
  private CodeResult verifiedLogin(Identity.Contact c, String name, boolean acceptTerms, String invite, String ip, String userAgent,
      boolean mayBeAdmin) {
    limiter.check("verify-ip:" + ip, 30, 900_000, "Too many attempts. Try again in 15 minutes.");
    Optional<Identity> existing = identities.findByTypeAndValue(c.type(), c.value());
    if (existing.isPresent()) {
      User u = users.findById(existing.get().userId).orElseThrow();
      return new CodeResult(false, startSession(u, ip, userAgent), u);
    }
    if (name == null || name.isBlank()) return new CodeResult(true, null, null);
    if (!acceptTerms) throw new IllegalArgumentException("Please accept the Terms and the paper-trading notice to continue.");
    if (!inviteOk(invite)) throw new IllegalArgumentException("DownStocks is invite-only for now. Check your invite code.");
    boolean admin = mayBeAdmin && c.type() == Identity.Type.EMAIL && adminEmails.contains(c.value());
    User u = lifecycle.create(c, cleanName(name), null, admin);
    return new CodeResult(false, startSession(u, ip, userAgent), u);
  }

  /** Adds a mobile number Firebase has verified to a logged-in account. */
  public void addVerifiedPhone(long userId, String phone) {
    Identity.Contact c = indianMobile(phone);
    if (identities.findByTypeAndValue(c.type(), c.value()).isPresent()) {
      throw new IllegalArgumentException("That number is already in use");
    }
    lifecycle.addIdentity(userId, c);
  }

  private static Identity.Contact indianMobile(String phone) {
    if (phone == null || !phone.startsWith("+91")) throw new IllegalArgumentException("Only Indian mobile numbers (+91) are supported for now.");
    Identity.Contact c = Identity.parse(phone);
    if (c.type() != Identity.Type.PHONE) throw new IllegalArgumentException("Only Indian mobile numbers (+91) are supported for now.");
    return c;
  }

  private boolean inviteOk(String invite) {
    return inviteCode.isEmpty() || (invite != null && MessageDigest.isEqual(
        invite.trim().getBytes(StandardCharsets.UTF_8), inviteCode.getBytes(StandardCharsets.UTF_8)));
  }

  // ---------------------------------------------------------------- password

  public CodeResult loginWithPassword(String raw, String password, String ip, String userAgent) {
    Identity.Contact c = Identity.parse(raw);
    limiter.check("pw-ip:" + ip, 20, 900_000, "Too many attempts. Try again in 15 minutes.");
    limiter.check("pw-id:" + c.value(), 8, 900_000, "Too many attempts for this account. Try again in 15 minutes, or log in with a code.");
    User u = identities.findByTypeAndValue(c.type(), c.value()).flatMap(i -> users.findById(i.userId)).orElse(null);
    String hash = u == null || u.passwordHash == null ? dummyHash : u.passwordHash;
    boolean ok = password != null && bcrypt.matches(password, hash) && u != null && u.passwordHash != null;
    if (!ok) throw new IllegalArgumentException("Wrong email or password. You can also log in with a one-time code.");
    limiter.reset("pw-id:" + c.value());
    return new CodeResult(false, startSession(u, ip, userAgent), u);
  }

  @Transactional
  public void changePassword(long userId, String current, String next) {
    User u = users.findById(userId).orElseThrow();
    if (u.passwordHash != null && (current == null || !bcrypt.matches(current, u.passwordHash))) {
      throw new IllegalArgumentException("Your current password is wrong");
    }
    u.passwordHash = next == null || next.isEmpty() ? null : bcrypt.encode(checkPassword(next));
    users.save(u);
  }

  static String checkPassword(String p) {
    if (p.length() < 8) throw new IllegalArgumentException("Use at least 8 characters for your password");
    if (p.getBytes(StandardCharsets.UTF_8).length > 72) throw new IllegalArgumentException("That password is too long");
    return p;
  }

  public static String cleanName(String n) {
    if (n == null || n.isBlank()) throw new IllegalArgumentException("Enter your name");
    String s = n.trim().replaceAll("\\s+", " ");
    if (s.length() > 60) s = s.substring(0, 60);
    if (s.chars().anyMatch(ch -> ch == '<' || ch == '>')) throw new IllegalArgumentException("Please use letters for your name");
    return s;
  }

  // ---------------------------------------------------------------- adding a second email or phone

  public Identity.Contact startAddContact(long userId, String raw, String ip) {
    Identity.Contact c = Identity.parse(raw);
    if (c.type() == Identity.Type.PHONE) throw new IllegalArgumentException("Please enter an email address.");
    if (identities.findByTypeAndValue(c.type(), c.value()).isPresent()) {
      throw new IllegalArgumentException("That " + (c.type() == Identity.Type.EMAIL ? "email" : "number") + " is already in use");
    }
    otp.issue(c, OtpService.Purpose.VERIFY, userId, ip);
    return c;
  }

  public void finishAddContact(long userId, String raw, String code) {
    Identity.Contact c = Identity.parse(raw);
    OtpService.OtpCode row = otp.check(c, OtpService.Purpose.VERIFY, code, true);
    if (row.userId == null || row.userId != userId) throw new IllegalArgumentException("That code was for another account");
    lifecycle.addIdentity(userId, c);
  }

  // ---------------------------------------------------------------- sessions

  private String startSession(User u, String ip, String userAgent) {
    if (u.status != User.Status.ACTIVE) throw new IllegalArgumentException("This account is disabled. Contact support.");
    byte[] raw = new byte[32];
    random.nextBytes(raw);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    SessionToken s = new SessionToken();
    s.tokenHash = sha256(token);
    s.userId = u.id;
    s.createdAt = Instant.now();
    s.expiresAt = s.createdAt.plus(TTL);
    s.ip = ip;
    s.userAgent = userAgent == null ? null : userAgent.substring(0, Math.min(200, userAgent.length()));
    sessions.save(s);
    lifecycle.touchLogin(u.id);
    return token;
  }

  public Optional<Principal> principal(String token) {
    if (token == null || token.isBlank() || token.length() > 100) return Optional.empty();
    String h = sha256(token);
    long now = System.currentTimeMillis();
    Cached c = cache.get(h);
    if (c != null && c.until > now) return Optional.of(c.p);
    Optional<Principal> p = sessions.findById(h)
        .filter(s -> s.expiresAt.isAfter(Instant.now()))
        .flatMap(s -> users.findById(s.userId))
        .filter(u -> u.status == User.Status.ACTIVE)
        .map(u -> new Principal(u.id, u.role));
    p.ifPresentOrElse(x -> cache.put(h, new Cached(x, now + CACHE_MS)), () -> cache.remove(h));
    return p;
  }

  @Transactional
  public void logout(String token) {
    if (token == null) return;
    String h = sha256(token);
    cache.remove(h);
    sessions.deleteById(h);
  }

  @Transactional
  public void logoutEverywhere(long userId) {
    sessions.deleteByUser(userId);
    forget(userId);
  }

  /** Drops cached sessions so a disabled or deleted account is locked out on its next request. */
  public void forget(long userId) {
    cache.values().removeIf(c -> c.p.userId() == userId);
  }

  @Scheduled(fixedDelay = 3_600_000, initialDelay = 120_000)
  @Transactional
  public void cleanup() {
    sessions.deleteExpired(Instant.now());
    cache.values().removeIf(c -> c.until < System.currentTimeMillis());
  }

  static String sha256(String s) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
