package com.downstocks.auth;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;

/** Single-user login with long-lived session tokens stored in the database, so a restart keeps you logged in. */
@Service
public class AuthService {
  private static final Duration TTL = Duration.ofDays(30);

  @Entity
  public static class SessionToken {
    @Id
    public String token;

    public String username;
    public Instant createdAt;
    public Instant expiresAt;
  }

  public interface Sessions extends JpaRepository<SessionToken, String> {}

  private final Sessions sessions;
  private final String user;
  private final String password;
  private final SecureRandom random = new SecureRandom();

  public AuthService(Sessions sessions, @Value("${downstocks.user}") String user,
      @Value("${downstocks.password}") String password) {
    this.sessions = sessions;
    this.user = user;
    this.password = password;
  }

  /** Returns a new session token, or null when the username or password is wrong. */
  public String login(String username, String pass) {
    if (username == null || pass == null) return null;
    boolean ok = MessageDigest.isEqual(username.trim().getBytes(), user.getBytes())
        && MessageDigest.isEqual(pass.getBytes(), password.getBytes());
    if (!ok) return null;
    byte[] raw = new byte[32];
    random.nextBytes(raw);
    SessionToken s = new SessionToken();
    s.token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    s.username = user;
    s.createdAt = Instant.now();
    s.expiresAt = s.createdAt.plus(TTL);
    sessions.save(s);
    return s.token;
  }

  public String userFor(String token) {
    if (token == null || token.isBlank()) return null;
    return sessions.findById(token)
        .filter(s -> s.expiresAt.isAfter(Instant.now()))
        .map(s -> s.username)
        .orElse(null);
  }

  public void logout(String token) {
    if (token != null) sessions.deleteById(token);
  }

  public String username() {
    return user;
  }
}
