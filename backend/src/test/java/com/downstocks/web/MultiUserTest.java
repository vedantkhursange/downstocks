package com.downstocks.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.downstocks.auth.OtpDelivery;
import com.downstocks.market.QuoteService;
import com.downstocks.support.LocalPostgres;
import com.downstocks.trading.Repos;
import com.downstocks.user.Identity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * End to end against a real Postgres with the Flyway schema: sign-up with one-time codes, and proof
 * that one user can never see or change another user's orders, positions, funds, watchlists,
 * journal or drawings.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "downstocks.offline=true",
    "downstocks.ignore-market-hours=true",
    "downstocks.auth.admin-emails=boss@test.dev",
    "downstocks.auth.secret=test-secret-test-secret-test-secret",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MultiUserTest {
  static final String RELIANCE = "NSE_EQ|INE002A01018";
  static EmbeddedPostgres pg;
  static final Map<String, String> codes = new ConcurrentHashMap<>();

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) throws Exception {
    Path base = LocalPostgres.targetDir().toPath().resolve("it");
    pg = LocalPostgres.start(base.resolve("pg"), 0, true);
    Path data = base.resolve("files");
    Files.createDirectories(data);
    writeInstruments(data.resolve("instruments-" + LocalDate.now() + ".json.gz"));
    r.add("spring.datasource.url", () -> pg.getJdbcUrl("postgres", "postgres"));
    r.add("spring.datasource.username", () -> "postgres");
    r.add("spring.datasource.password", () -> "postgres");
    r.add("DOWNSTOCKS_DATA", data::toString);
  }

  @AfterAll
  void stop() throws Exception {
    pg.close();
  }

  /** Captures codes instead of sending them. */
  @TestConfiguration
  static class Codes {
    @Bean
    @Primary
    OtpDelivery capturingDelivery(ObjectProvider<JavaMailSender> mail) {
      return new OtpDelivery(mail, "", "test", false, "") {
        @Override
        public boolean canSend(Identity.Type type) {
          return true;
        }

        @Override
        public void send(Identity.Contact to, String code) {
          codes.put(to.value(), code);
        }
      };
    }
  }

  @LocalServerPort int port;
  @Autowired QuoteService quotes;
  @Autowired Repos.Trades trades;
  @Autowired JdbcTemplate jdbc;
  final ObjectMapper json = new ObjectMapper();
  final HttpClient http = HttpClient.newHttpClient();

  @BeforeAll
  void prices() {
    quotes.override(RELIANCE, 1000);
  }

  // ---------------------------------------------------------------- helpers

  record Res(int status, JsonNode body, String cookie) {}

  Res call(String method, String path, Object body, String cookie, boolean csrf) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body instanceof String s ? s : json.writeValueAsString(body)))
        .header("Content-Type", "application/json");
    if (csrf) b.header("X-DownStocks", "1");
    if (cookie != null) b.header("Cookie", cookie);
    HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    String set = res.headers().firstValue("set-cookie").map(c -> c.split(";")[0]).orElse(null);
    return new Res(res.statusCode(), res.body().isEmpty() ? null : json.readTree(res.body()), set);
  }

  Res get(String path, String cookie) throws Exception {
    return call("GET", path, null, cookie, false);
  }

  Res post(String path, Object body, String cookie) throws Exception {
    return call("POST", path, body, cookie, true);
  }

  String signUp(String email, String name) throws Exception {
    assertEquals(200, post("/api/auth/code", Map.of("contact", email), null).status());
    String code = codes.get(email.toLowerCase());
    Res first = post("/api/auth/verify", Map.of("contact", email, "code", code), null);
    assertTrue(first.body().path("needsProfile").asBoolean(), "new person is asked for a name first");
    Res done = post("/api/auth/verify", Map.of("contact", email, "code", code, "name", name, "acceptTerms", true), null);
    assertEquals(200, done.status(), String.valueOf(done.body()));
    assertNotNull(done.cookie());
    return done.cookie();
  }

  static void writeInstruments(Path file) throws Exception {
    String data = "[" + String.join(",",
        "{\"segment\":\"NSE_EQ\",\"instrument_type\":\"EQ\",\"instrument_key\":\"" + RELIANCE + "\",\"trading_symbol\":\"RELIANCE\",\"name\":\"RELIANCE INDUSTRIES\",\"lot_size\":1,\"tick_size\":10}",
        "{\"segment\":\"NSE_EQ\",\"instrument_type\":\"EQ\",\"instrument_key\":\"NSE_EQ|INE062A01020\",\"trading_symbol\":\"SBIN\",\"name\":\"STATE BANK OF INDIA\",\"lot_size\":1,\"tick_size\":5}",
        "{\"segment\":\"NSE_INDEX\",\"instrument_type\":\"INDEX\",\"instrument_key\":\"NSE_INDEX|Nifty 50\",\"trading_symbol\":\"NIFTY\",\"name\":\"Nifty 50\",\"lot_size\":1,\"tick_size\":5}")
        + "]";
    try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
      out.write(data.getBytes());
    }
  }

  // ---------------------------------------------------------------- tests

  @Test
  void loggedOutVisitorsCannotTrade() throws Exception {
    assertEquals(401, get("/api/positions", null).status());
    assertEquals(401, post("/api/orders", Map.of("instrumentKey", RELIANCE), null).status());
    assertEquals(200, get("/api/health", null).status());
    assertEquals(200, get("/actuator/health/readiness", null).status());
  }

  @Test
  void loggedOutVisitorsCanBrowseMarketData() throws Exception {
    assertEquals(200, get("/api/status", null).status());
    assertEquals(200, get("/api/market/overview", null).status());
    assertEquals(200, get("/api/quotes?keys=" + java.net.URLEncoder.encode(RELIANCE, java.nio.charset.StandardCharsets.UTF_8), null).status());
    assertEquals(200, get("/api/instruments/search?q=REL", null).status());
    // ...but nothing personal, and no writes
    assertEquals(401, get("/api/watchlists", null).status());
    assertEquals(401, get("/api/drawings?key=x", null).status());
    assertEquals(401, post("/api/watchlists", Map.of("name", "x"), null).status());
  }

  @Test
  void pagesAreRecheckedSoDeploysShowUpAtOnce() throws Exception {
    var res = http.send(java.net.http.HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/markets")).build(),
        HttpResponse.BodyHandlers.discarding());
    assertEquals("no-cache", res.headers().firstValue("Cache-Control").orElse(""));
    assertEquals(java.util.Optional.empty(), res.headers().firstValue("Last-Modified"));
  }

  @Test
  void mobileLoginIsOffUntilSmsIsSetUp() throws Exception {
    assertEquals(400, post("/api/auth/code", Map.of("contact", "98765 43210"), null).status());
    assertEquals(false, get("/api/auth/config", null).body().path("phone").asBoolean(true));
  }

  String page(String path) throws Exception {
    var res = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(), HttpResponse.BodyHandlers.ofString());
    return res.statusCode() + " " + res.body();
  }

  @Test
  void searchEnginesGetTitlesSitemapAndGuides() throws Exception {
    // This test server is not prod, so it must ask search engines to stay away.
    assertTrue(page("/robots.txt").contains("Disallow: /"));
    String sitemap = page("/sitemap.xml");
    assertTrue(sitemap.startsWith("200 ") && sitemap.contains("/learn/what-is-paper-trading"), sitemap);
    String markets = page("/markets");
    assertTrue(markets.contains("<title>Live NSE Stock Prices") && markets.contains("name=\"description\""), markets);
    assertTrue(markets.contains("noindex"));
    String guide = page("/learn/stop-loss-order-explained");
    assertTrue(guide.startsWith("200 ") && guide.contains("<h1>Stop-Loss Order Explained") && guide.contains("application/ld+json"));
    assertTrue(page("/learn/no-such-guide").startsWith("404 "));
    assertTrue(page("/missing-file.png").startsWith("404 "));
  }

  @Test
  void writesWithoutTheCsrfHeaderAreRefused() throws Exception {
    String a = signUp("csrf@test.dev", "Csrf");
    assertEquals(403, call("POST", "/api/funds/add", Map.of("amount", 10), a, false).status());
  }

  @Test
  void eachUserOnlySeesTheirOwnData() throws Exception {
    String a = signUp("asha@test.dev", "Asha");
    String b = signUp("Bala@Test.dev", "Bala");

    Res placed = post("/api/orders", Map.of("instrumentKey", RELIANCE, "side", "BUY", "product", "MIS",
        "orderType", "MARKET", "qty", 10), a);
    assertEquals(200, placed.status(), String.valueOf(placed.body()));
    assertEquals("COMPLETE", placed.body().path("status").asText());
    assertFalse(placed.body().has("userId"), "owner id is never sent to the browser");
    long orderId = placed.body().path("id").asLong();

    Res limit = post("/api/orders", Map.of("instrumentKey", RELIANCE, "side", "BUY", "product", "CNC",
        "orderType", "LIMIT", "qty", 5, "price", 900), a);
    assertEquals("OPEN", limit.body().path("status").asText());
    long openId = limit.body().path("id").asLong();

    assertEquals(1, get("/api/positions", a).body().size());
    assertEquals(0, get("/api/positions", b).body().size());
    assertEquals(0, get("/api/orders", b).body().size());
    assertEquals(0, get("/api/trades?date=all", b).body().size());
    assertEquals(2, get("/api/orders", a).body().size());

    // B cannot cancel or modify A's orders: they look like they don't exist.
    assertEquals(400, call("DELETE", "/api/orders/" + openId, null, b, true).status());
    assertEquals(400, call("PATCH", "/api/orders/" + openId, Map.of("qty", 1), b, true).status());
    assertEquals("OPEN", get("/api/orders", a).body().findValues("status").stream()
        .filter(n -> n.asText().equals("OPEN")).findFirst().orElseThrow().asText());

    double aCash = get("/api/funds", a).body().path("summary").path("cash").asDouble();
    double bCash = get("/api/funds", b).body().path("summary").path("cash").asDouble();
    assertEquals(100000, bCash, 0.001);
    assertTrue(aCash < 100000, "A paid charges");
    assertEquals(1, get("/api/funds", b).body().path("history").size());

    // Watchlists: three defaults each, and B can't touch A's.
    JsonNode aLists = get("/api/watchlists", a).body();
    assertEquals(3, aLists.size());
    long aList = aLists.get(0).path("id").asLong();
    assertEquals(400, call("PATCH", "/api/watchlists/" + aList, Map.of("name", "hacked"), b, true).status());
    assertEquals(400, call("DELETE", "/api/watchlists/" + aList, null, b, true).status());

    // Drawings are per user.
    assertEquals(200, call("PUT", "/api/drawings?key=" + RELIANCE.replace("|", "%7C"), "[{\"t\":1}]", a, true).status());
    assertTrue(get("/api/drawings?key=" + RELIANCE.replace("|", "%7C"), a).body().path("saved").asBoolean());
    assertFalse(get("/api/drawings?key=" + RELIANCE.replace("|", "%7C"), b).body().path("saved").asBoolean());

    // Toasts are per user.
    assertTrue(get("/api/events?after=0", a).body().size() > 0);
    assertEquals(0, get("/api/events?after=0", b).body().size());

    // A exits the position; B has nothing to exit.
    assertEquals(400, post("/api/positions/exit", Map.of("instrumentKey", RELIANCE, "product", "MIS"), b).status());
    assertEquals(200, post("/api/positions/exit", Map.of("instrumentKey", RELIANCE, "product", "MIS"), a).status());
    assertTrue(orderId > 0);
  }

  @Test
  void adminPagesNeedTheAdminRole() throws Exception {
    String user = signUp("someone@test.dev", "Someone");
    assertEquals(404, get("/api/admin/stats", user).status());
    String boss = signUp("boss@test.dev", "Boss");
    Res stats = get("/api/admin/stats", boss);
    assertEquals(200, stats.status());
    assertTrue(stats.body().path("users").asLong() >= 2);
    // Practice price overrides affect everyone, so only admins may set them.
    assertEquals(404, post("/api/practice/price", Map.of("instrumentKey", RELIANCE, "ltp", 1), user).status());
  }

  @Test
  void wrongCodesAreLimitedAndExistingUsersLogIn() throws Exception {
    String cookie = signUp("chitra@test.dev", "Chitra");
    assertEquals(200, post("/api/auth/logout", null, cookie).status());
    assertEquals(401, get("/api/me", cookie).status());

    // Five wrong tries burn a code. (A real code was hashed; this one can never match.)
    String email = "chitra@test.dev";
    jdbc.update("delete from otp_code");
    jdbc.update("insert into otp_code (target, purpose, code_hash, created_at, expires_at, attempts) "
        + "values (?, 'LOGIN', 'x', now(), now() + interval '5 minutes', 0)", email);
    for (int i = 0; i < 5; i++) {
      assertEquals(400, post("/api/auth/verify", Map.of("contact", email, "code", "000000"), null).status());
    }
    Res burned = post("/api/auth/verify", Map.of("contact", email, "code", "000000"), null);
    assertTrue(burned.body().path("error").asText().contains("Too many wrong tries"));
  }

  @Test
  void passwordLoginAndAccountDeletion() throws Exception {
    String cookie = signUp("esha@test.dev", "Esha");
    assertEquals(400, post("/api/me/password", Map.of("next", "short"), cookie).status());
    assertEquals(200, post("/api/me/password", Map.of("next", "a-long-password"), cookie).status());
    assertEquals(400, post("/api/auth/password", Map.of("contact", "esha@test.dev", "password", "wrong-password"), null).status());
    Res ok = post("/api/auth/password", Map.of("contact", "ESHA@test.dev", "password", "a-long-password"), null);
    assertEquals(200, ok.status());
    String c2 = ok.cookie();
    post("/api/orders", Map.of("instrumentKey", RELIANCE, "side", "BUY", "product", "MIS", "orderType", "MARKET", "qty", 1), c2);
    long id = get("/api/me", c2).body().path("id").asLong();
    assertTrue(trades.findByUserIdOrderByIdAsc(id).size() > 0);

    assertEquals(200, call("DELETE", "/api/me", null, c2, true).status());
    assertEquals(401, get("/api/me", c2).status());
    assertEquals(401, get("/api/me", cookie).status());
    assertEquals(0, trades.findByUserIdOrderByIdAsc(id).size(), "trades are deleted with the account");
    assertEquals(0, jdbc.queryForObject("select count(*) from account where user_id = ?", Long.class, id));
    assertEquals(0, jdbc.queryForObject("select count(*) from watchlist where user_id = ?", Long.class, id));
  }
}
