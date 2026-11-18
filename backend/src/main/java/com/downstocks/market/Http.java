package com.downstocks.market;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Shared outbound HTTP client for market-data calls. */
@Component
public class Http {
  private static final String UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) DownStocks/0.1";
  private final HttpClient client = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(8))
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build();
  private final ObjectMapper json;

  public Http(ObjectMapper json) {
    this.json = json;
  }

  public byte[] bytes(String url) throws IOException, InterruptedException {
    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(60))
        .header("User-Agent", UA)
        .GET().build();
    HttpResponse<byte[]> res = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode() + " for " + url);
    return res.body();
  }

  public JsonNode getJson(String url) throws IOException, InterruptedException {
    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(10))
        .header("User-Agent", UA)
        .header("Accept", "application/json")
        .GET().build();
    HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode() + " for " + url);
    return json.readTree(res.body());
  }

  public ObjectMapper json() {
    return json;
  }
}
