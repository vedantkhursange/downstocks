package com.downstocks.seo;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Learn articles, written as HTML files in resources/seo/learn. Each starts with a few "key: value"
 * lines (title, description, date, order), then a line "---", then the article body.
 */
@Component
public class Articles {
  public record Article(String slug, String title, String description, String date, int order, String body) {}

  private final Map<String, Article> bySlug = new LinkedHashMap<>();

  public Articles() throws IOException {
    Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath*:seo/learn/*.html");
    List<Article> list = new ArrayList<>();
    for (Resource r : files) {
      String name = r.getFilename();
      if (name == null) continue;
      try (InputStream in = r.getInputStream()) {
        list.add(parse(name.replace(".html", ""), new String(in.readAllBytes(), StandardCharsets.UTF_8)));
      }
    }
    list.sort(Comparator.comparingInt(Article::order));
    for (Article a : list) bySlug.put(a.slug(), a);
  }

  static Article parse(String slug, String text) {
    int split = text.indexOf("\n---\n");
    Map<String, String> head = new LinkedHashMap<>();
    for (String line : text.substring(0, Math.max(split, 0)).split("\n")) {
      int c = line.indexOf(':');
      if (c > 0) head.put(line.substring(0, c).trim(), line.substring(c + 1).trim());
    }
    String body = split >= 0 ? text.substring(split + 5) : text;
    return new Article(slug, head.getOrDefault("title", slug), head.getOrDefault("description", ""),
        head.getOrDefault("date", "2026-11-21"), Integer.parseInt(head.getOrDefault("order", "99")), body);
  }

  public List<Article> all() {
    return List.copyOf(bySlug.values());
  }

  public Optional<Article> get(String slug) {
    return Optional.ofNullable(bySlug.get(slug));
  }
}
