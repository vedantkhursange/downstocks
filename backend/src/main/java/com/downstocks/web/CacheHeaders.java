package com.downstocks.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Makes every deploy reach browsers straight away. The page itself (index.html, served for every app
 * route) must be re-checked on each visit; the built JS/CSS files have a content hash in their names,
 * so they can be cached for a year. Without this, browsers kept old pages: the container image stamps
 * all files with a 1970 date, so "changed since?" was always answered "no".
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CacheHeaders extends OncePerRequestFilter {
  @Override
  protected boolean shouldNotFilter(HttpServletRequest req) {
    return req.getRequestURI().startsWith("/api/") || req.getRequestURI().startsWith("/actuator/");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    if (req.getRequestURI().startsWith("/assets/")) {
      res.setHeader("Cache-Control", "public, max-age=31536000, immutable");
    } else {
      res.setHeader("Cache-Control", "no-cache");
    }
    chain.doFilter(req, res);
  }
}
