package com.downstocks.seo;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** robots.txt, sitemap.xml, the Learn articles (plain server-rendered HTML), and every app page's head tags. */
@RestController
public class SeoController {
  private final Seo seo;
  private final Articles articles;

  public SeoController(Seo seo, Articles articles) {
    this.seo = seo;
    this.articles = articles;
  }

  @GetMapping(value = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
  public String robots() {
    return seo.robots();
  }

  @GetMapping(value = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
  public String sitemap() {
    return seo.sitemap();
  }

  /** The web app for every non-API page, with that page's title, description and preview tags. */
  @GetMapping(value = {"/", "/{p:(?!api$|learn$)[^.]*}", "/{p:(?!api$|learn$)[^.]*}/{q:[^.]*}",
      "/{p:(?!api$|learn$)[^.]*}/{q:[^.]*}/{r:[^.]*}"}, produces = MediaType.TEXT_HTML_VALUE)
  public String app(HttpServletRequest req, HttpServletResponse res) {
    seo.pageHeaders().forEach(res::setHeader);
    return seo.page(req.getRequestURI());
  }

  @GetMapping(value = {"/learn", "/learn/"}, produces = MediaType.TEXT_HTML_VALUE)
  public String learnIndex(HttpServletResponse res) {
    seo.pageHeaders().forEach(res::setHeader);
    StringBuilder b = new StringBuilder("<h1>Learn trading, the safe way</h1>\n<p class=\"lead\">Short, plain-English guides for "
        + "beginners in the Indian stock market. Read one, then practise it on DownStocks with virtual money.</p>\n<div class=\"cards\">\n");
    for (Articles.Article a : articles.all()) {
      b.append("<a class=\"card\" href=\"/learn/").append(a.slug()).append("\"><b>").append(Seo.esc(a.title()))
          .append("</b><span>").append(Seo.esc(a.description())).append("</span></a>\n");
    }
    b.append("</div>\n");
    Seo.Meta m = new Seo.Meta("Learn Stock Trading for Beginners (India) – Free Guides | DownStocks",
        "Free beginner guides to paper trading, stop-loss orders, intraday vs delivery, position sizing and options, "
            + "written for the Indian stock market.", true, breadcrumbs("Learn", "/learn", null, null));
    return LearnPage.render(seo, m, seo.siteUrl() + "/learn", b.toString(), null);
  }

  @GetMapping(value = "/learn/{slug}", produces = MediaType.TEXT_HTML_VALUE)
  public ResponseEntity<String> learn(@PathVariable String slug, HttpServletResponse res) {
    seo.pageHeaders().forEach(res::setHeader);
    return articles.get(slug).map(a -> {
      String url = seo.siteUrl() + "/learn/" + a.slug();
      String ld = "{\"@context\":\"https://schema.org\",\"@graph\":[{\"@type\":\"Article\",\"headline\":\"" + Seo.jsonEsc(a.title())
          + "\",\"description\":\"" + Seo.jsonEsc(a.description()) + "\",\"datePublished\":\"" + a.date() + "\",\"dateModified\":\""
          + a.date() + "\",\"inLanguage\":\"en-IN\",\"mainEntityOfPage\":\"" + url + "\",\"image\":\"" + seo.siteUrl()
          + "/og.png\",\"author\":{\"@type\":\"Organization\",\"name\":\"DownStocks\",\"url\":\"" + seo.siteUrl()
          + "/\"},\"publisher\":{\"@type\":\"Organization\",\"name\":\"DownStocks\",\"logo\":{\"@type\":\"ImageObject\",\"url\":\""
          + seo.siteUrl() + "/favicon.svg\"}}}," + breadcrumbItems("Learn", "/learn", a.title(), "/learn/" + a.slug()) + "]}";
      Seo.Meta m = new Seo.Meta(a.title() + " | DownStocks", a.description(), true, ld);
      String body = "<nav class=\"crumbs\"><a href=\"/learn\">Learn</a> › <span>" + Seo.esc(a.title()) + "</span></nav>\n<article>\n<h1>"
          + Seo.esc(a.title()) + "</h1>\n<p class=\"meta\">Updated " + a.date() + " · DownStocks guides</p>\n" + a.body() + "\n</article>";
      return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(LearnPage.render(seo, m, url, body, a.slug()));
    }).orElseGet(() -> ResponseEntity.status(404).contentType(MediaType.TEXT_HTML)
        .body(LearnPage.render(seo, new Seo.Meta("Page not found | DownStocks", "", false, null), seo.siteUrl() + "/learn",
            "<h1>Page not found</h1><p><a href=\"/learn\">See all guides</a></p>", null)));
  }

  private String breadcrumbs(String name, String path, String name2, String path2) {
    return "{\"@context\":\"https://schema.org\"," + breadcrumbItems(name, path, name2, path2).substring(1);
  }

  private String breadcrumbItems(String name, String path, String name2, String path2) {
    String items = "{\"@type\":\"ListItem\",\"position\":1,\"name\":\"DownStocks\",\"item\":\"" + seo.siteUrl() + "/\"},"
        + "{\"@type\":\"ListItem\",\"position\":2,\"name\":\"" + name + "\",\"item\":\"" + seo.siteUrl() + path + "\"}";
    if (name2 != null) {
      items += ",{\"@type\":\"ListItem\",\"position\":3,\"name\":\"" + Seo.jsonEsc(name2) + "\",\"item\":\"" + seo.siteUrl() + path2 + "\"}";
    }
    return "{\"@type\":\"BreadcrumbList\",\"itemListElement\":[" + items + "]}";
  }

  /** The shared look of the Learn pages: plain HTML and CSS, readable without JavaScript. */
  static final class LearnPage {
    private LearnPage() {}

    static String render(Seo seo, Seo.Meta m, String canonical, String body, String currentSlug) {
      return "<!doctype html>\n<html lang=\"en-IN\">\n<head>\n<meta charset=\"UTF-8\" />\n"
          + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\" />\n"
          + "<meta name=\"theme-color\" content=\"#0b1220\" />\n<link rel=\"icon\" type=\"image/svg+xml\" href=\"/favicon.svg\" />\n"
          + seo.head(m, canonical, currentSlug == null ? "website" : "article") + "<style>" + CSS + "</style>\n</head>\n<body>\n"
          + "<header class=\"top\"><a class=\"brand\" href=\"/\"><img src=\"/favicon.svg\" alt=\"\" width=\"26\" height=\"26\" /> DownStocks</a>"
          + "<nav><a href=\"/markets\">Markets</a><a href=\"/learn\">Learn</a><a href=\"/login\">Log in</a>"
          + "<a class=\"btn\" href=\"/signup\">Sign up free</a></nav></header>\n<main>\n" + body + "\n"
          + "<aside class=\"cta\"><b>Practise this with ₹1,00,000 of virtual money</b><p>Live NSE prices, real charges, zero risk. "
          + "Sign up with Google or email in 30 seconds. No KYC.</p><a class=\"btn\" href=\"/signup\">Start paper trading free</a></aside>\n"
          + "</main>\n<footer><p><b>Paper trading only.</b> Virtual money, simulated orders. This is education, not investment advice. "
          + "DownStocks is not a broker and is not affiliated with NSE, BSE or SEBI.</p><p><a href=\"/\">Home</a> · <a href=\"/learn\">Learn</a> · "
          + "<a href=\"/markets\">Live markets</a> · <a href=\"/terms\">Terms</a> · <a href=\"/privacy\">Privacy</a></p></footer>\n</body>\n</html>\n";
    }

    static final String CSS = ":root{--bg:#0b1220;--panel:#111a2b;--border:#1f2b42;--text:#e6edf7;--muted:#9aa8bf;--accent:#14b8a6;--ink:#042f2e}"
        + "@media (prefers-color-scheme:light){:root{--bg:#f4f6fa;--panel:#fff;--border:#e2e8f0;--text:#0f172a;--muted:#5b6b82;--accent:#0f766e;--ink:#fff}}"
        + "*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:17px/1.7 -apple-system,BlinkMacSystemFont,'Segoe UI',Inter,Roboto,Arial,sans-serif}"
        + "a{color:var(--accent)}.top{max-width:1000px;margin:0 auto;display:flex;justify-content:space-between;align-items:center;gap:12px;padding:14px 18px;flex-wrap:wrap}"
        + ".brand{display:flex;align-items:center;gap:8px;font-weight:800;color:var(--text);text-decoration:none}.top nav{display:flex;gap:16px;align-items:center;font-size:15px}"
        + ".top nav a{text-decoration:none;font-weight:600}.btn{display:inline-block;background:var(--accent);color:var(--ink)!important;padding:8px 16px;border-radius:8px;text-decoration:none;font-weight:700}"
        + "main{max-width:760px;margin:0 auto;padding:10px 18px 40px}h1{font-size:clamp(28px,5vw,40px);line-height:1.15;letter-spacing:-.02em;margin:18px 0 10px}"
        + "h2{font-size:24px;margin:34px 0 8px;letter-spacing:-.01em}h3{font-size:19px;margin:24px 0 6px}.meta,.crumbs{color:var(--muted);font-size:14px}"
        + ".lead{font-size:19px;color:var(--muted)}table{border-collapse:collapse;width:100%;margin:14px 0;font-size:15px}th,td{border:1px solid var(--border);padding:8px 10px;text-align:left;vertical-align:top}"
        + "th{background:var(--panel)}.note{background:var(--panel);border:1px solid var(--border);border-left:4px solid var(--accent);padding:12px 16px;border-radius:8px}"
        + ".cards{display:grid;gap:12px;margin-top:18px}.card{display:block;background:var(--panel);border:1px solid var(--border);border-radius:12px;padding:16px;text-decoration:none;color:var(--text)}"
        + ".card b{display:block;font-size:18px;margin-bottom:4px}.card span{color:var(--muted);font-size:15px}.card:hover{border-color:var(--accent)}"
        + ".cta{margin-top:36px;background:var(--panel);border:1px solid var(--accent);border-radius:14px;padding:20px}.cta p{color:var(--muted);margin:6px 0 14px}"
        + "footer{border-top:1px solid var(--border);color:var(--muted);font-size:14px;padding:16px 18px;max-width:1000px;margin:0 auto}code{background:var(--panel);padding:1px 6px;border-radius:5px}";
  }
}
