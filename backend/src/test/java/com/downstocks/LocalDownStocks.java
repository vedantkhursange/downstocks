package com.downstocks;

import com.downstocks.support.LocalPostgres;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;

/**
 * Runs the public site on a laptop with its own embedded Postgres:
 *   cd backend && mvn spring-boot:test-run
 * Opens on http://localhost:8095. Data stays in ../.local-data (git-ignored). One-time codes are
 * printed in the console. Sign up as admin@localhost.test to see the admin page.
 */
public final class LocalDownStocks {
  public static void main(String[] args) throws Exception {
    Path root = Path.of(System.getProperty("user.dir")).getParent().resolve(".local-data");
    EmbeddedPostgres pg = LocalPostgres.start(root.resolve("pg"), 54395, false);
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      try {
        pg.close();
      } catch (Exception ignored) {
        // shutting down anyway
      }
    }));
    System.setProperty("spring.datasource.url", pg.getJdbcUrl("postgres", "postgres"));
    System.setProperty("DOWNSTOCKS_DATA", root.resolve("files").toString());
    SpringApplication app = new SpringApplication(DownStocksApplication.class);
    app.setAdditionalProfiles("local");
    app.run(args);
  }
}
