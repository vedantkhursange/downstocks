package com.downstocks.auth;

import com.downstocks.user.CurrentUser;
import com.downstocks.user.User;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Every /api call needs a logged-in session except the sign-in endpoints and health. The session
 * comes from the HttpOnly cookie (the web app) or an Authorization: Bearer header (scripts).
 * Cookie-authenticated writes must carry the X-DownStocks header, which another site's page cannot
 * add without CORS permission, so forged cross-site requests are refused. /api/admin needs ADMIN.
 */
@Component
@Order(1)
public class AuthFilter extends OncePerRequestFilter {
  public static final String COOKIE = "ds_session";
  public static final String CSRF_HEADER = "X-DownStocks";
  private static final Set<String> PUBLIC = Set.of(
      "/api/health", "/api/auth/config", "/api/auth/code", "/api/auth/verify", "/api/auth/password");
  private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

  private final AuthService auth;

  public AuthFilter(AuthService auth) {
    this.auth = auth;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest req) {
    return !req.getRequestURI().startsWith("/api/");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    res.setHeader("Cache-Control", "no-store"); // live, per-user data: never cache
    String path = req.getRequestURI();
    boolean writes = !SAFE_METHODS.contains(req.getMethod());
    if (writes && req.getHeader(CSRF_HEADER) == null && req.getHeader("Authorization") == null) {
      deny(res, 403, "Missing request header");
      return;
    }
    if (PUBLIC.contains(path)) {
      chain.doFilter(req, res);
      return;
    }
    Optional<AuthService.Principal> p = auth.principal(token(req));
    if (p.isEmpty()) {
      deny(res, 401, "Please log in");
      return;
    }
    if (path.startsWith("/api/admin/") && p.get().role() != User.Role.ADMIN) {
      deny(res, 404, "Not found");
      return;
    }
    req.setAttribute(CurrentUser.ATTR_ID, p.get().userId());
    req.setAttribute(CurrentUser.ATTR_ROLE, p.get().role());
    chain.doFilter(req, res);
  }

  static String token(HttpServletRequest req) {
    String header = req.getHeader("Authorization");
    if (header != null && header.startsWith("Bearer ")) return header.substring(7).trim();
    Cookie[] cookies = req.getCookies();
    if (cookies != null) for (Cookie c : cookies) if (COOKIE.equals(c.getName())) return c.getValue();
    return null;
  }

  private static void deny(HttpServletResponse res, int status, String message) throws IOException {
    res.setStatus(status);
    res.setContentType("application/json");
    res.getWriter().write("{\"error\":\"" + message + "\"}");
  }
}
