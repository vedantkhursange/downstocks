package com.downstocks.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Mobile-number and Google login through Firebase. The browser signs in with Firebase (it sends the
 * SMS code, or shows Google's account picker) and gets back a signed ID token. This class checks that
 * token the way Firebase documents for servers without the Admin SDK: RS256 signed by one of Google's
 * published keys, issued for our project, recent, and from the phone or Google sign-in method.
 */
@Component
public class FirebasePhone {
  private static final String CERTS = "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com";
  private static final Pattern MAX_AGE = Pattern.compile("max-age=(\\d+)");
  private static final long SKEW = 60;

  private final String projectId;
  private final Function<String, PublicKey> keys;
  private final Clock clock;
  private final ObjectMapper json = new ObjectMapper();

  @Autowired
  public FirebasePhone(@Value("${downstocks.firebase.project-id:}") String projectId) {
    this(projectId, null, Clock.systemUTC());
  }

  FirebasePhone(String projectId, Function<String, PublicKey> keys, Clock clock) {
    this.projectId = projectId == null ? "" : projectId.trim();
    this.keys = keys != null ? keys : new GoogleKeys(clock);
    this.clock = clock;
  }

  public boolean enabled() {
    return !projectId.isEmpty();
  }

  /** What a Firebase token proves: a phone number, or a Google account's verified email and name. */
  public record Verified(String provider, String phone, String email, String name) {}

  /** The phone number the token proves, as Firebase gives it (e.g. +919876543210). */
  public String verifiedPhone(String idToken) {
    Verified v = verify(idToken);
    if (!"phone".equals(v.provider())) throw bad();
    return v.phone();
  }

  public Verified verify(String idToken) {
    if (!enabled()) throw new IllegalStateException("Mobile login is not set up on this server yet.");
    try {
      String[] parts = idToken == null ? new String[0] : idToken.split("\\.");
      if (parts.length != 3) throw bad();
      JsonNode header = json.readTree(Base64.getUrlDecoder().decode(parts[0]));
      JsonNode claims = json.readTree(Base64.getUrlDecoder().decode(parts[1]));
      if (!"RS256".equals(header.path("alg").asText())) throw bad();
      PublicKey key = keys.apply(header.path("kid").asText());
      if (key == null) throw bad();
      Signature sig = Signature.getInstance("SHA256withRSA");
      sig.initVerify(key);
      sig.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
      if (!sig.verify(Base64.getUrlDecoder().decode(parts[2]))) throw bad();

      long now = clock.instant().getEpochSecond();
      if (!projectId.equals(claims.path("aud").asText())) throw bad();
      if (!("https://securetoken.google.com/" + projectId).equals(claims.path("iss").asText())) throw bad();
      if (claims.path("exp").asLong() < now - SKEW) throw new IllegalArgumentException("That code has expired. Please ask for a new one.");
      if (claims.path("iat").asLong() > now + SKEW || claims.path("auth_time").asLong() > now + SKEW) throw bad();
      if (now - claims.path("auth_time").asLong() > 600) throw new IllegalArgumentException("Please verify your number again.");
      if (claims.path("sub").asText().isEmpty()) throw bad();
      String provider = claims.path("firebase").path("sign_in_provider").asText();
      if ("phone".equals(provider)) {
        String phone = claims.path("phone_number").asText();
        if (phone.isEmpty()) throw bad();
        return new Verified(provider, phone, null, null);
      }
      if ("google.com".equals(provider)) {
        String email = claims.path("email").asText();
        if (email.isEmpty() || !claims.path("email_verified").asBoolean(false)) throw bad();
        return new Verified(provider, null, email, claims.path("name").asText(""));
      }
      if ("facebook.com".equals(provider)) {
        // Facebook only shares an email its user has confirmed; Firebase still marks it unverified.
        String email = claims.path("email").asText();
        if (email.isEmpty()) throw new IllegalArgumentException("Facebook didn't share your email. Please use Google or your email.");
        return new Verified(provider, null, email, claims.path("name").asText(""));
      }
      throw bad();
    } catch (IllegalArgumentException | IllegalStateException e) {
      throw e;
    } catch (Exception e) {
      throw bad();
    }
  }

  private static IllegalArgumentException bad() {
    return new IllegalArgumentException("We couldn't verify that sign-in. Please try again.");
  }

  /** Google's signing certificates, cached for as long as Google says they are valid. */
  static final class GoogleKeys implements Function<String, PublicKey> {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Clock clock;
    private volatile Map<String, PublicKey> current = Map.of();
    private volatile long until;

    GoogleKeys(Clock clock) {
      this.clock = clock;
    }

    @Override
    public PublicKey apply(String kid) {
      if (clock.millis() >= until || !current.containsKey(kid)) refresh();
      return current.get(kid);
    }

    private synchronized void refresh() {
      if (clock.millis() < until - 3_000_000 && !current.isEmpty()) return; // refreshed very recently
      try {
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(CERTS)).timeout(Duration.ofSeconds(8)).build(),
            HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) return;
        JsonNode node = new ObjectMapper().readTree(res.body());
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        Map<String, PublicKey> next = new HashMap<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = node.fields(); it.hasNext(); ) {
          Map.Entry<String, JsonNode> e = it.next();
          next.put(e.getKey(), cf.generateCertificate(new ByteArrayInputStream(e.getValue().asText().getBytes(StandardCharsets.US_ASCII))).getPublicKey());
        }
        long maxAge = 3600;
        Matcher m = MAX_AGE.matcher(res.headers().firstValue("cache-control").orElse(""));
        if (m.find()) maxAge = Long.parseLong(m.group(1));
        current = Map.copyOf(next);
        until = clock.millis() + maxAge * 1000;
      } catch (Exception e) {
        // keep the keys we had; verification fails closed if we have none
      }
    }
  }
}
