package com.downstocks.auth;

import com.downstocks.user.AuditLog;
import com.downstocks.user.CurrentUser;
import com.downstocks.user.Identity;
import com.downstocks.user.User;
import com.downstocks.user.UserLifecycle;
import com.downstocks.user.UserRepos;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Sign-up, login, logout and the person's own profile. */
@RestController
@RequestMapping("/api")
public class AuthController {
  private final AuthService auth;
  private final OtpDelivery delivery;
  private final UserRepos.Users users;
  private final UserRepos.Identities identities;
  private final UserLifecycle lifecycle;
  private final AuditLog audit;
  private final boolean secureCookie;

  public AuthController(AuthService auth, OtpDelivery delivery, UserRepos.Users users, UserRepos.Identities identities,
      UserLifecycle lifecycle, AuditLog audit, @Value("${downstocks.auth.secure-cookie:false}") boolean secureCookie) {
    this.auth = auth;
    this.delivery = delivery;
    this.users = users;
    this.identities = identities;
    this.lifecycle = lifecycle;
    this.audit = audit;
    this.secureCookie = secureCookie;
  }

  public record ContactRequest(String contact) {}

  public record VerifyRequest(String contact, String code, String name, String password, boolean acceptTerms, String invite) {}

  public record PasswordLoginRequest(String contact, String password) {}

  public record PasswordChange(String current, String next) {}

  public record NameChange(String name) {}

  public record CodeRequest(String contact, String code) {}

  // ---------------------------------------------------------------- public

  @GetMapping("/auth/config")
  public Map<String, Object> config() {
    return Map.of(
        "email", delivery.canSend(Identity.Type.EMAIL),
        "phone", delivery.canSend(Identity.Type.PHONE),
        "inviteRequired", auth.inviteRequired());
  }

  @PostMapping("/auth/code")
  public Map<String, Object> sendCode(@RequestBody ContactRequest r, HttpServletRequest req) {
    Identity.Contact c = auth.sendCode(r.contact(), req.getRemoteAddr());
    return Map.of("sentTo", c.masked(), "type", c.type());
  }

  @PostMapping("/auth/verify")
  public Map<String, Object> verify(@RequestBody VerifyRequest r, HttpServletRequest req, HttpServletResponse res) {
    AuthService.CodeResult out = auth.verifyCode(r.contact(), r.code(), r.name(), r.password(), r.acceptTerms(),
        r.invite(), req.getRemoteAddr(), req.getHeader("User-Agent"));
    if (out.needsProfile()) return Map.of("needsProfile", true);
    setCookie(res, out.token(), AuthService.TTL);
    return Map.of("user", view(out.user()));
  }

  @PostMapping("/auth/password")
  public Map<String, Object> passwordLogin(@RequestBody PasswordLoginRequest r, HttpServletRequest req, HttpServletResponse res) {
    AuthService.CodeResult out = auth.loginWithPassword(r.contact(), r.password(), req.getRemoteAddr(), req.getHeader("User-Agent"));
    setCookie(res, out.token(), AuthService.TTL);
    return Map.of("user", view(out.user()));
  }

  // ---------------------------------------------------------------- logged in

  @PostMapping("/auth/logout")
  public Map<String, Object> logout(HttpServletRequest req, HttpServletResponse res) {
    auth.logout(AuthFilter.token(req));
    setCookie(res, "", Duration.ZERO);
    return Map.of("ok", true);
  }

  @PostMapping("/auth/logout-all")
  public Map<String, Object> logoutAll(HttpServletResponse res) {
    long id = CurrentUser.id();
    auth.logoutEverywhere(id);
    audit.log(id, "LOGOUT_ALL", null);
    setCookie(res, "", Duration.ZERO);
    return Map.of("ok", true);
  }

  @GetMapping("/me")
  public Map<String, Object> me() {
    return view(users.findById(CurrentUser.id()).orElseThrow());
  }

  @PatchMapping("/me")
  public Map<String, Object> rename(@RequestBody NameChange r) {
    User u = users.findById(CurrentUser.id()).orElseThrow();
    u.displayName = AuthService.cleanName(r.name());
    users.save(u);
    return view(u);
  }

  @PostMapping("/me/password")
  public Map<String, Object> password(@RequestBody PasswordChange r) {
    long id = CurrentUser.id();
    auth.changePassword(id, r.current(), r.next());
    audit.log(id, "PASSWORD_CHANGED", null);
    return Map.of("ok", true);
  }

  @PostMapping("/me/contact/code")
  public Map<String, Object> addContactCode(@RequestBody ContactRequest r, HttpServletRequest req) {
    Identity.Contact c = auth.startAddContact(CurrentUser.id(), r.contact(), req.getRemoteAddr());
    return Map.of("sentTo", c.masked());
  }

  @PostMapping("/me/contact/verify")
  public Map<String, Object> addContactVerify(@RequestBody CodeRequest r) {
    auth.finishAddContact(CurrentUser.id(), r.contact(), r.code());
    return me();
  }

  @GetMapping("/me/activity")
  public List<AuditLog.Entry> activity() {
    return audit.recent(CurrentUser.id());
  }

  /** Deletes the account and every order, trade, journal entry and setting in it. Cannot be undone. */
  @DeleteMapping("/me")
  public Map<String, Object> deleteAccount(HttpServletResponse res) {
    long id = CurrentUser.id();
    auth.logoutEverywhere(id);
    lifecycle.delete(id);
    setCookie(res, "", Duration.ZERO);
    return Map.of("ok", true);
  }

  private Map<String, Object> view(User u) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", u.id);
    m.put("name", u.displayName);
    m.put("role", u.role);
    m.put("hasPassword", u.passwordHash != null);
    m.put("createdAt", u.createdAt);
    for (Identity i : identities.findByUserId(u.id)) {
      m.put(i.type == Identity.Type.EMAIL ? "email" : "phone", i.value);
    }
    return m;
  }

  /** True behind Cloudflare (X-Forwarded-Proto: https), so the cookie is Secure on the domain but still works on the http dev IP. */
  private static boolean overHttps() {
    var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
    return attrs instanceof org.springframework.web.context.request.ServletRequestAttributes s && s.getRequest().isSecure();
  }

  private void setCookie(HttpServletResponse res, String token, Duration maxAge) {
    ResponseCookie c = ResponseCookie.from(AuthFilter.COOKIE, token)
        .httpOnly(true)
        .secure(secureCookie || overHttps())
        .sameSite("Lax")
        .path("/")
        .maxAge(maxAge)
        .build();
    res.addHeader(HttpHeaders.SET_COOKIE, c.toString());
  }
}
