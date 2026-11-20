package com.downstocks.user;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import java.util.regex.Pattern;

/** An email address or phone number a user logs in with. One user can have one of each. */
@Entity
@Table(name = "auth_identity")
public class Identity {
  public enum Type { EMAIL, PHONE }

  private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]{1,190}\\.[^@\\s]{2,}$");
  private static final Pattern INDIAN_MOBILE = Pattern.compile("^[6-9]\\d{9}$");

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public Long userId;

  @Enumerated(EnumType.STRING)
  public Type type;

  /** Lower-cased email, or a phone number as +91XXXXXXXXXX. */
  public String value;

  public Instant verifiedAt;

  /** A normalised email or phone, or an error the person can act on. */
  public record Contact(Type type, String value) {
    public String masked() {
      if (type == Type.PHONE) return value.substring(0, 3) + "******" + value.substring(value.length() - 4);
      int at = value.indexOf('@');
      return value.charAt(0) + "***" + value.substring(at);
    }
  }

  /** Accepts "name@example.com", "9876543210", "+91 98765 43210" or "098765-43210". */
  public static Contact parse(String raw) {
    if (raw == null || raw.isBlank()) throw new IllegalArgumentException("Enter your email or mobile number");
    String s = raw.trim();
    if (s.contains("@")) {
      String e = s.toLowerCase(Locale.ROOT).replaceAll("\\.+$", ""); // "name@gmail.com." is a common typo
      if (!EMAIL.matcher(e).matches() || e.length() > 254) throw new IllegalArgumentException("That email doesn't look right");
      return new Contact(Type.EMAIL, e);
    }
    String digits = s.replaceAll("[\\s\\-()]", "");
    if (digits.startsWith("+91")) digits = digits.substring(3);
    else if (digits.startsWith("91") && digits.length() == 12) digits = digits.substring(2);
    else if (digits.startsWith("0") && digits.length() == 11) digits = digits.substring(1);
    if (!INDIAN_MOBILE.matcher(digits).matches()) {
      throw new IllegalArgumentException("Enter a 10-digit Indian mobile number or an email");
    }
    return new Contact(Type.PHONE, "+91" + digits);
  }
}
