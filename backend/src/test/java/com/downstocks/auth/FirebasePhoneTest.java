package com.downstocks.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class FirebasePhoneTest {
  static final String PROJECT = "downstocks-test";
  static final Instant NOW = Instant.parse("2026-11-21T10:00:00Z");
  static final KeyPair GOOD = keys();
  static final KeyPair OTHER = keys();
  final FirebasePhone fb = new FirebasePhone(PROJECT, kid -> "k1".equals(kid) ? GOOD.getPublic() : null,
      Clock.fixed(NOW, ZoneOffset.UTC));

  static KeyPair keys() {
    try {
      KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
      g.initialize(2048);
      return g.generateKeyPair();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String token(PrivateKey key, String kid, String claims) throws Exception {
    Base64.Encoder b = Base64.getUrlEncoder().withoutPadding();
    String head = b.encodeToString(("{\"alg\":\"RS256\",\"kid\":\"" + kid + "\"}").getBytes(StandardCharsets.UTF_8));
    String body = b.encodeToString(claims.getBytes(StandardCharsets.UTF_8));
    Signature s = Signature.getInstance("SHA256withRSA");
    s.initSign(key);
    s.update((head + "." + body).getBytes(StandardCharsets.US_ASCII));
    return head + "." + body + "." + b.encodeToString(s.sign());
  }

  static String claims(String aud, long exp, String provider, String phone) {
    long t = NOW.getEpochSecond();
    return "{\"iss\":\"https://securetoken.google.com/" + aud + "\",\"aud\":\"" + aud + "\",\"sub\":\"u1\",\"iat\":" + (t - 30)
        + ",\"auth_time\":" + (t - 30) + ",\"exp\":" + exp + ",\"phone_number\":\"" + phone
        + "\",\"firebase\":{\"sign_in_provider\":\"" + provider + "\"}}";
  }

  @Test
  void acceptsAGenuinePhoneToken() throws Exception {
    long exp = NOW.getEpochSecond() + 3600;
    assertEquals("+919876543210", fb.verifiedPhone(token(GOOD.getPrivate(), "k1", claims(PROJECT, exp, "phone", "+919876543210"))));
  }

  @Test
  void refusesForgedExpiredOrForeignTokens() throws Exception {
    long exp = NOW.getEpochSecond() + 3600;
    // signed by someone else's key
    assertThrows(IllegalArgumentException.class, () -> fb.verifiedPhone(token(OTHER.getPrivate(), "k1", claims(PROJECT, exp, "phone", "+919876543210"))));
    // another Firebase project
    assertThrows(IllegalArgumentException.class, () -> fb.verifiedPhone(token(GOOD.getPrivate(), "k1", claims("someone-else", exp, "phone", "+919876543210"))));
    // expired
    assertThrows(IllegalArgumentException.class, () -> fb.verifiedPhone(token(GOOD.getPrivate(), "k1", claims(PROJECT, NOW.getEpochSecond() - 3600, "phone", "+919876543210"))));
    // not a phone sign-in
    assertThrows(IllegalArgumentException.class, () -> fb.verifiedPhone(token(GOOD.getPrivate(), "k1", claims(PROJECT, exp, "password", "+919876543210"))));
    // unknown key id, and garbage
    assertThrows(IllegalArgumentException.class, () -> fb.verifiedPhone(token(GOOD.getPrivate(), "k9", claims(PROJECT, exp, "phone", "+919876543210"))));
    assertThrows(IllegalArgumentException.class, () -> fb.verifiedPhone("not.a.token"));
  }

  @Test
  void acceptsGoogleSignInOnlyWithAVerifiedEmail() throws Exception {
    long t = NOW.getEpochSecond();
    String base = "{\"iss\":\"https://securetoken.google.com/" + PROJECT + "\",\"aud\":\"" + PROJECT + "\",\"sub\":\"g1\",\"iat\":" + (t - 5)
        + ",\"auth_time\":" + (t - 5) + ",\"exp\":" + (t + 3600) + ",\"name\":\"Asha\",\"email\":\"asha@gmail.com\",\"firebase\":{\"sign_in_provider\":\"google.com\"}";
    FirebasePhone.Verified v = fb.verify(token(GOOD.getPrivate(), "k1", base + ",\"email_verified\":true}"));
    assertEquals("asha@gmail.com", v.email());
    assertEquals("Asha", v.name());
    assertThrows(IllegalArgumentException.class, () -> fb.verify(token(GOOD.getPrivate(), "k1", base + ",\"email_verified\":false}")));
    // a Google token is not a phone proof
    assertThrows(IllegalArgumentException.class, () -> fb.verifiedPhone(token(GOOD.getPrivate(), "k1", base + ",\"email_verified\":true}")));
  }

  @Test
  void isOffUntilConfigured() {
    assertThrows(IllegalStateException.class, () -> new FirebasePhone("").verifiedPhone("x.y.z"));
  }
}
