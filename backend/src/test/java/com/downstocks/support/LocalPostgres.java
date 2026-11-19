package com.downstocks.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A real PostgreSQL 16 running inside the JVM (no Docker needed). Its binaries and data stay in
 * folders we choose, so on this Mac everything lives on the external SSD.
 */
public final class LocalPostgres {
  private LocalPostgres() {}

  public static EmbeddedPostgres start(Path dataDir, int port, boolean clean) throws IOException {
    Files.createDirectories(dataDir);
    Path work = dataDir.getParent().resolve("pg-bin");
    Files.createDirectories(work);
    return EmbeddedPostgres.builder()
        .setOverrideWorkingDirectory(work.toFile())
        .setDataDirectory(dataDir.toFile())
        .setCleanDataDirectory(clean)
        .setPort(port)
        .start();
  }

  public static File targetDir() {
    return new File(System.getProperty("user.dir"), "target");
  }
}
