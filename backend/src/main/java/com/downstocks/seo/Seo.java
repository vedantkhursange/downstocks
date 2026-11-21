package com.downstocks.seo;

import com.downstocks.market.Instrument;
import com.downstocks.market.InstrumentService;
import com.downstocks.market.WatchlistService;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Search-engine basics for a single-page app: the server writes the right title, description,
 * canonical link, social-preview tags and structured data into each page's HTML, so crawlers and link
 * previews see them without running JavaScript. Only prod is indexable; dev (the bare IP) says noindex.
 */
@Component
public class Seo {
  public static final String SITE = "DownStocks";
  static final String DEFAULT_TITLE = "DownStocks – Free Paper Trading App for Indian Stock Market (NSE)";
  static final String DEFAULT_DESC = "Practise stock market trading for free with ₹1,00,000 virtual money and live NSE prices. "
      + "Paper trade stocks, intraday, futures and options, learn stop-loss and position sizing, and get a free trade coach. No KYC, no payment.";

  private final String siteUrl;
  private final boolean indexable;
  private final InstrumentService instruments;
  private final Articles articles;
  private volatile String template;

  public Seo(@Value("${downstocks.seo.site-url:https://downstocks.online}") String siteUrl,
      @Value("${downstocks.seo.indexable:false}") boolean indexable, InstrumentService instruments, Articles articles) {
    this.siteUrl = siteUrl.replaceAll("/+$", "");
    this.indexable = indexable;
    this.instruments = instruments;
    this.articles = articles;
  }

  public boolean indexable() {
    return indexable;
  }

  public String siteUrl() {
    return siteUrl;
  }

  /** Title, description and whether search engines may list it, for one app path. */
  public record Meta(String title, String description, boolean index, String jsonLd) {}

  public Meta meta(String path) {
    String p = path == null || path.isEmpty() ? "/" : path;
    switch (p) {
      case "/":
        return new Meta(DEFAULT_TITLE, DEFAULT_DESC, true, homeJsonLd());
      case "/markets":
        return new Meta("Live NSE Stock Prices, Top Gainers & Losers – Free | DownStocks",
            "Live prices for NIFTY 50, BANKNIFTY, SENSEX and popular NSE stocks, with today's top gainers and losers. "
                + "Open any chart and paper trade it free with virtual money.", true, null);
      case "/options":
        return new Meta("Free Option Chain with Greeks – NIFTY, BANKNIFTY | Paper Trade Options | DownStocks",
            "Live option chain with open interest, IV and Greeks for NIFTY, BANKNIFTY and stock options. "
                + "Practise options trading with virtual money before you risk real money.", true, null);
      case "/signup":
        return new Meta("Create a Free Paper Trading Account – ₹1,00,000 Virtual Money | DownStocks",
            "Sign up with Google or email in 30 seconds. Get ₹1,00,000 of virtual money to practise trading Indian stocks, "
                + "F&O and intraday. No bank details, no KYC.", true, null);
      case "/login":
        return new Meta("Log in | DownStocks", DEFAULT_DESC, false, null);
      case "/terms":
        return new Meta("Terms of Use | DownStocks", "The terms for using DownStocks, a free paper-trading practice site.", true, null);
      case "/privacy":
        return new Meta("Privacy Policy | DownStocks", "What DownStocks collects, why, and how to delete your account.", true, null);
      default:
        break;
    }
    if (p.startsWith("/chart/")) {
      String key = URLDecoder.decode(p.substring(7), StandardCharsets.UTF_8);
      Instrument i = instruments.get(key);
      if (i != null) {
        String s = i.symbol();
        String name = i.name() == null || i.name().isBlank() ? s : i.name();
        return new Meta(s + " Live Chart & Price – Paper Trade " + s + " Free | DownStocks",
            "Live " + s + " (" + name + ") chart with 1-minute to weekly candles, VWAP and drawing tools. "
                + "Practise trading " + s + " with virtual money: no risk, no KYC.", true, null);
      }
    }
    // Every other path is part of the logged-in app (orders, positions, profile...): keep it out of search.
    return new Meta("DownStocks · Paper trading", DEFAULT_DESC, false, null);
  }

  /** index.html with this path's head tags written in. */
  public String page(String path) {
    Meta m = meta(path);
    String canonical = siteUrl + (path == null || path.equals("/") ? "/" : path);
    return template().replaceFirst("(?s)<title>.*?</title>", java.util.regex.Matcher.quoteReplacement(head(m, canonical, "website")));
  }

  public String head(Meta m, String canonical, String ogType) {
    StringBuilder h = new StringBuilder();
    h.append("<title>").append(esc(m.title())).append("</title>\n");
    h.append("    <meta name=\"description\" content=\"").append(esc(m.description())).append("\" />\n");
    h.append("    <meta name=\"robots\" content=\"").append(indexable && m.index() ? "index, follow, max-image-preview:large" : "noindex, nofollow").append("\" />\n");
    if (indexable) h.append("    <link rel=\"canonical\" href=\"").append(esc(canonical)).append("\" />\n");
    h.append("    <meta property=\"og:site_name\" content=\"DownStocks\" />\n");
    h.append("    <meta property=\"og:type\" content=\"").append(ogType).append("\" />\n");
    h.append("    <meta property=\"og:title\" content=\"").append(esc(m.title())).append("\" />\n");
    h.append("    <meta property=\"og:description\" content=\"").append(esc(m.description())).append("\" />\n");
    h.append("    <meta property=\"og:url\" content=\"").append(esc(canonical)).append("\" />\n");
    h.append("    <meta property=\"og:image\" content=\"").append(siteUrl).append("/og.png\" />\n");
    h.append("    <meta property=\"og:image:width\" content=\"1200\" />\n    <meta property=\"og:image:height\" content=\"630\" />\n");
    h.append("    <meta property=\"og:locale\" content=\"en_IN\" />\n");
    h.append("    <meta name=\"twitter:card\" content=\"summary_large_image\" />\n");
    h.append("    <meta name=\"twitter:title\" content=\"").append(esc(m.title())).append("\" />\n");
    h.append("    <meta name=\"twitter:description\" content=\"").append(esc(m.description())).append("\" />\n");
    h.append("    <meta name=\"twitter:image\" content=\"").append(siteUrl).append("/og.png\" />\n");
    if (m.jsonLd() != null) h.append("    <script type=\"application/ld+json\">").append(m.jsonLd()).append("</script>\n");
    return h.toString();
  }

  private String homeJsonLd() {
    String org = "{\"@type\":\"Organization\",\"@id\":\"" + siteUrl + "/#org\",\"name\":\"DownStocks\",\"url\":\"" + siteUrl
        + "/\",\"logo\":\"" + siteUrl + "/favicon.svg\"}";
    String site = "{\"@type\":\"WebSite\",\"@id\":\"" + siteUrl + "/#website\",\"name\":\"DownStocks\",\"url\":\"" + siteUrl
        + "/\",\"inLanguage\":\"en-IN\",\"publisher\":{\"@id\":\"" + siteUrl + "/#org\"}}";
    String app = "{\"@type\":\"WebApplication\",\"name\":\"DownStocks Paper Trading\",\"url\":\"" + siteUrl
        + "/\",\"applicationCategory\":\"FinanceApplication\",\"operatingSystem\":\"Web\",\"description\":\"" + jsonEsc(DEFAULT_DESC)
        + "\",\"offers\":{\"@type\":\"Offer\",\"price\":\"0\",\"priceCurrency\":\"INR\"}}";
    StringBuilder faq = new StringBuilder("{\"@type\":\"FAQPage\",\"mainEntity\":[");
    List<String[]> qs = Faq.ITEMS;
    for (int i = 0; i < qs.size(); i++) {
      if (i > 0) faq.append(',');
      faq.append("{\"@type\":\"Question\",\"name\":\"").append(jsonEsc(qs.get(i)[0]))
          .append("\",\"acceptedAnswer\":{\"@type\":\"Answer\",\"text\":\"").append(jsonEsc(qs.get(i)[1])).append("\"}}");
    }
    faq.append("]}");
    return "{\"@context\":\"https://schema.org\",\"@graph\":[" + org + "," + site + "," + app + "," + faq + "]}";
  }

  public String robots() {
    if (!indexable) return "User-agent: *\nDisallow: /\n";
    return "User-agent: *\nAllow: /\nDisallow: /api/\n"
        + "Disallow: /orders\nDisallow: /positions\nDisallow: /holdings\nDisallow: /journal\nDisallow: /coach\n"
        + "Disallow: /funds\nDisallow: /profile\nDisallow: /admin\nDisallow: /scanner\nDisallow: /login\n\n"
        + "Sitemap: " + siteUrl + "/sitemap.xml\n";
  }

  public String sitemap() {
    List<String[]> urls = new ArrayList<>();
    String today = LocalDate.now().toString();
    urls.add(new String[] {"/", "daily", "1.0"});
    urls.add(new String[] {"/markets", "hourly", "0.9"});
    urls.add(new String[] {"/options", "daily", "0.8"});
    urls.add(new String[] {"/signup", "monthly", "0.8"});
    urls.add(new String[] {"/learn", "weekly", "0.8"});
    for (Articles.Article a : articles.all()) urls.add(new String[] {"/learn/" + a.slug(), "monthly", "0.7"});
    for (String k : List.of("NSE_INDEX|Nifty 50", "NSE_INDEX|Nifty Bank", "BSE_INDEX|SENSEX")) {
      if (instruments.get(k) != null) urls.add(new String[] {"/chart/" + enc(k), "daily", "0.6"});
    }
    for (String s : WatchlistService.DEFAULT_STOCKS) {
      Instrument i = instruments.equity(s);
      if (i != null) urls.add(new String[] {"/chart/" + enc(i.key()), "daily", "0.5"});
    }
    urls.add(new String[] {"/terms", "yearly", "0.2"});
    urls.add(new String[] {"/privacy", "yearly", "0.2"});
    StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
    for (String[] u : urls) {
      x.append("  <url><loc>").append(esc(siteUrl + u[0])).append("</loc><lastmod>").append(today)
          .append("</lastmod><changefreq>").append(u[1]).append("</changefreq><priority>").append(u[2]).append("</priority></url>\n");
    }
    return x.append("</urlset>\n").toString();
  }

  private String template() {
    String t = template;
    if (t != null) return t;
    try (InputStream in = new ClassPathResource("static/index.html").getInputStream()) {
      t = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      // Tests and backend-only runs have no built web app.
      t = "<!doctype html><html lang=\"en-IN\"><head><meta charset=\"UTF-8\" /><title>DownStocks</title></head><body><div id=\"root\"></div></body></html>";
    }
    template = t;
    return t;
  }

  static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
  }

  public static String esc(String s) {
    return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }

  static String jsonEsc(String s) {
    return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("<", "\\u003c");
  }

  /** The home page FAQ: shown on the page and given to Google as structured data. */
  public static final class Faq {
    public static final List<String[]> ITEMS = List.of(
        new String[] {"What is paper trading?",
            "Paper trading means practising buying and selling stocks with virtual money instead of real money. You see real, live prices and real charges, but nothing you do can lose real money, so it is a safe way to learn."},
        new String[] {"Is DownStocks free?",
            "Yes. DownStocks is free to use. You get ₹1,00,000 of virtual money when you sign up, and you can reset it any time."},
        new String[] {"Do I need a demat account, KYC or bank details?",
            "No. You only need an email address or a Google account. DownStocks never asks for PAN, Aadhaar, bank or card details."},
        new String[] {"Can I paper trade intraday, futures and options?",
            "Yes. You can practise intraday (MIS), delivery (CNC), futures and options with market, limit, stop-loss and bracket orders, using live NSE prices."},
        new String[] {"Are the prices real?",
            "DownStocks uses live market prices for NSE stocks, indices and F&O, so practice feels like the real market. Prices can occasionally be delayed."},
        new String[] {"Will paper trading profits mean I'll make money with real trading?",
            "Not necessarily. Paper trading teaches how orders, margins, charges and risk work, but real trading also involves emotions, slippage and the risk of losing money. DownStocks is for learning, not investment advice."});

    private Faq() {}
  }

  public Map<String, String> pageHeaders() {
    return indexable ? Map.of() : Map.of("X-Robots-Tag", "noindex, nofollow");
  }
}
