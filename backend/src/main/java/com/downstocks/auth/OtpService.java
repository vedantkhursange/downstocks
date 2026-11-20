package com.downstocks.auth;

import com.downstocks.user.Identity;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Six-digit one-time codes for email and phone. Only a keyed hash of each code is stored, a code works
 * for 5 minutes, and five wrong tries burn it.
 */
@Service
public class OtpService {
  public static final Duration TTL = Duration.ofMinutes(5);
  public static final int MAX_TRIES = 5;

  public enum Purpose { LOGIN, VERIFY }

  @Entity(name = "OtpCode")
  @Table(name = "otp_code")
  public static class OtpCode {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public String target;
    public String purpose;
    /** For VERIFY codes: the account the new email or phone will be added to. */
    public Long userId;
    public String codeHash;
    public Instant createdAt;
    public Instant expiresAt;
    public int attempts;
    public Instant consumedAt;
  }

  public interface Codes extends JpaRepository<OtpCode, Long> {
    List<OtpCode> findByTargetAndPurposeAndConsumedAtIsNullOrderByIdDesc(String target, String purpose);

    @Modifying
    @Query("delete from OtpCode c where c.createdAt < ?1")
    int deleteOlderThan(Instant t);
  }

  private final Codes codes;
  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OtpService.class);
  private final OtpDelivery delivery;
  private final RateLimiter limiter;
  private final byte[] secret;
  private final SecureRandom random = new SecureRandom();

  public OtpService(Codes codes, OtpDelivery delivery, RateLimiter limiter, @Value("${downstocks.auth.secret:}") String secret) {
    this.codes = codes;
    this.delivery = delivery;
    this.limiter = limiter;
    byte[] s = secret.getBytes(StandardCharsets.UTF_8);
    if (s.length == 0) {
      s = new byte[32];
      random.nextBytes(s); // dev: codes stop working after a restart, which is fine
    }
    this.secret = s;
  }

  /** Creates and sends a code. Limits: 1 a minute and 5 an hour per address, 20 an hour per IP. */
  @Transactional
  public void issue(Identity.Contact to, Purpose purpose, Long userId, String ip) {
    if (!delivery.canSend(to.type())) {
      throw new IllegalArgumentException(to.type() == Identity.Type.PHONE
          ? "Mobile number codes are coming soon. Please use your email for now."
          : "Email codes are not set up on this server yet.");
    }
    limiter.check("otp-ip:" + ip, 20, 3_600_000, "Too many codes requested from your network. Try again in an hour.");
    limiter.check("otp-1m:" + to.value(), 1, 60_000, "Please wait a minute before asking for another code.");
    limiter.check("otp-1h:" + to.value(), 5, 3_600_000, "Too many codes for this address. Try again in an hour.");
    for (OtpCode old : codes.findByTargetAndPurposeAndConsumedAtIsNullOrderByIdDesc(to.value(), purpose.name())) {
      old.consumedAt = Instant.now(); // only the newest code works
    }
    String code = String.format("%06d", random.nextInt(1_000_000));
    OtpCode c = new OtpCode();
    c.target = to.value();
    c.purpose = purpose.name();
    c.userId = userId;
    c.codeHash = hash(to.value(), code);
    c.createdAt = Instant.now();
    c.expiresAt = c.createdAt.plus(TTL);
    codes.save(c);
    try {
      delivery.send(to, code);
    } catch (RuntimeException e) {
      limiter.reset("otp-1m:" + to.value()); // nothing was sent, so don't make them wait
      log.warn("Could not send a code to {}: {}", to.value(), e.toString());
      throw new IllegalArgumentException("We couldn't send a code to that address. Check it and try again.");
    }
  }

  /**
   * Checks a code. With consume=false a correct code stays usable (used when sign-up still needs the
   * person's name); a wrong code always counts as a try.
   */
  @Transactional(noRollbackFor = IllegalArgumentException.class)
  public OtpCode check(Identity.Contact to, Purpose purpose, String code, boolean consume) {
    String clean = code == null ? "" : code.replaceAll("\\s", "");
    List<OtpCode> list = codes.findByTargetAndPurposeAndConsumedAtIsNullOrderByIdDesc(to.value(), purpose.name());
    OtpCode c = list.isEmpty() ? null : list.get(0);
    if (c == null || c.expiresAt.isBefore(Instant.now())) {
      throw new IllegalArgumentException("That code has expired. Ask for a new one.");
    }
    if (c.attempts >= MAX_TRIES) throw new IllegalArgumentException("Too many wrong tries. Ask for a new code.");
    boolean ok = clean.matches("\\d{6}") && MessageDigest.isEqual(
        c.codeHash.getBytes(StandardCharsets.UTF_8), hash(to.value(), clean).getBytes(StandardCharsets.UTF_8));
    if (!ok) {
      c.attempts++;
      codes.save(c);
      int left = MAX_TRIES - c.attempts;
      throw new IllegalArgumentException(left > 0 ? "Wrong code. " + left + (left == 1 ? " try" : " tries") + " left."
          : "Too many wrong tries. Ask for a new code.");
    }
    if (consume) {
      c.consumedAt = Instant.now();
      codes.save(c);
    }
    return c;
  }

  @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
  @Transactional
  public void cleanup() {
    codes.deleteOlderThan(Instant.now().minus(Duration.ofDays(1)));
  }

  private String hash(String target, String code) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret, "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal((target + ":" + code).getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
