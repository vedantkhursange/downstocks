package com.downstocks.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Requires a session token on every /api call except login and health. */
@Component
@Order(1)
public class AuthFilter extends OncePerRequestFilter {
  private final AuthService auth;

  public AuthFilter(AuthService auth) {
    this.auth = auth;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest req) {
    String p = req.getRequestURI();
    return !p.startsWith("/api/") || p.equals("/api/auth/login") || p.equals("/api/health");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    res.setHeader("Cache-Control", "no-store"); // live data: never let the browser reuse an old answer
    String header = req.getHeader("Authorization");
    String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : req.getParameter("token");
    String user = auth.userFor(token);
    if (user == null) {
      res.setStatus(401);
      res.setContentType("application/json");
      res.getWriter().write("{\"error\":\"Please log in\"}");
      return;
    }
    req.setAttribute("user", user);
    chain.doFilter(req, res);
  }
}
