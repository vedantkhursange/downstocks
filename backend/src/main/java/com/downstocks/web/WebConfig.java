package com.downstocks.web;

import com.downstocks.trading.OrderService;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Serves the single-page app for every non-API path, and turns errors into readable JSON. */
public final class WebConfig {
  private WebConfig() {}

  @Controller
  public static class Spa {
    // The first segment is never "api": an unknown API path gets a 404, not the web page.
    @GetMapping({"/", "/{p:(?!api$)[^.]*}", "/{p:(?!api$)[^.]*}/{q:[^.]*}", "/{p:(?!api$)[^.]*}/{q:[^.]*}/{r:[^.]*}"})
    public String index() {
      return "forward:/index.html";
    }
  }

  @RestControllerAdvice
  public static class Errors {
    private static final Logger log = LoggerFactory.getLogger(Errors.class);

    @ExceptionHandler(OrderService.Rejected.class)
    public ResponseEntity<Map<String, Object>> rejected(OrderService.Rejected e) {
      return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, Object>> bad(RuntimeException e) {
      return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> other(Exception e) {
      log.warn("Request failed", e);
      return ResponseEntity.status(500).body(Map.of("error", "Something went wrong: " + e.getMessage()));
    }
  }
}
