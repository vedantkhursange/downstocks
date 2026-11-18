package com.downstocks.options;

import com.downstocks.market.Instrument;
import com.downstocks.market.InstrumentService;
import com.downstocks.market.Quote;
import com.downstocks.market.QuoteService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Builds option chains from the instruments master, live option prices and locally computed Greeks. */
@Service
public class OptionChainService {
  public record Side(
      String instrumentKey, String symbol, double ltp, double changePct, long oi, long volume, double iv,
      double delta, double gamma, double theta, double vega) {}

  public record Strike(double strike, Side call, Side put) {}

  public record Chain(
      String underlying, String underlyingKey, double spot, long expiry, String expiryDate, int lotSize, double atm,
      double pcr, double maxPain, List<Strike> strikes, List<Map<String, Object>> futures) {}

  private final InstrumentService instruments;
  private final QuoteService quotes;

  public OptionChainService(InstrumentService instruments, QuoteService quotes) {
    this.instruments = instruments;
    this.quotes = quotes;
  }

  public List<String> underlyings() {
    return instruments.optionUnderlyings();
  }

  public List<Map<String, Object>> expiries(String underlying) {
    TreeMap<Long, Boolean> exp = new TreeMap<>();
    for (Instrument i : instruments.derivatives(underlying)) if (i.isOption()) exp.put(i.expiry(), true);
    List<Map<String, Object>> out = new ArrayList<>();
    for (Long e : exp.keySet()) out.add(Map.of("expiry", e, "date", LocalDate.ofInstant(Instant.ofEpochMilli(e), java.time.ZoneId.of("Asia/Kolkata")).toString()));
    return out;
  }

  public Chain chain(String underlying, Long expiry, int around) {
    List<Instrument> all = instruments.derivatives(underlying);
    if (all.isEmpty()) throw new IllegalArgumentException("No F&O contracts for " + underlying);
    long exp = expiry != null ? expiry
        : all.stream().filter(Instrument::isOption).mapToLong(Instrument::expiry).min().orElseThrow();
    String uKey = all.get(0).underlyingKey();
    Instrument under = instruments.get(uKey);
    if (under == null) under = instruments.equity(underlying);
    Quote uq = under == null ? null : quotes.get(under.key());
    double spot = uq == null ? 0 : uq.ltp();

    TreeMap<Double, Instrument[]> byStrike = new TreeMap<>();
    int lot = 1;
    for (Instrument i : all) {
      if (!i.isOption() || i.expiry() != exp) continue;
      Instrument[] pair = byStrike.computeIfAbsent(i.strike(), k -> new Instrument[2]);
      pair["CE".equals(i.type()) ? 0 : 1] = i;
      lot = i.lotSize();
    }
    if (byStrike.isEmpty()) throw new IllegalArgumentException("No options for that expiry");
    double atm = spot > 0 ? closest(byStrike.keySet(), spot) : byStrike.keySet().stream().toList().get(byStrike.size() / 2);
    List<Double> strikes = new ArrayList<>(byStrike.keySet());
    int idx = strikes.indexOf(atm);
    List<Double> window = strikes.subList(Math.max(0, idx - around), Math.min(strikes.size(), idx + around + 1));

    List<String> keys = new ArrayList<>();
    for (double k : window) for (Instrument i : byStrike.get(k)) if (i != null) keys.add(i.key());
    Map<String, Quote> qs = quotes.getAll(keys);
    double years = Math.max((exp - System.currentTimeMillis()) / (365.0 * 86_400_000), 1.0 / (365 * 24));

    List<Strike> rows = new ArrayList<>();
    long callOi = 0, putOi = 0;
    Map<Double, long[]> oiByStrike = new LinkedHashMap<>();
    for (double k : window) {
      Instrument[] pair = byStrike.get(k);
      Side c = side(pair[0], qs, true, spot, years);
      Side p = side(pair[1], qs, false, spot, years);
      rows.add(new Strike(k, c, p));
      long co = c == null ? 0 : c.oi(), po = p == null ? 0 : p.oi();
      callOi += co;
      putOi += po;
      oiByStrike.put(k, new long[] {co, po});
    }
    double pcr = callOi == 0 ? 0 : Math.round(putOi * 100.0 / callOi) / 100.0;
    double maxPain = maxPain(oiByStrike);

    List<Map<String, Object>> futs = new ArrayList<>();
    for (Instrument i : all) {
      if (!"FUT".equals(i.type())) continue;
      Quote q = quotes.peek(i.key());
      Map<String, Object> f = new LinkedHashMap<>();
      f.put("instrumentKey", i.key());
      f.put("symbol", i.symbol());
      f.put("expiry", i.expiry());
      f.put("lotSize", i.lotSize());
      f.put("ltp", q == null ? null : q.ltp());
      futs.add(f);
    }
    String date = LocalDate.ofInstant(Instant.ofEpochMilli(exp), java.time.ZoneId.of("Asia/Kolkata")).toString();
    return new Chain(underlying, under == null ? uKey : under.key(), spot, exp, date, lot, atm, pcr, maxPain, rows, futs);
  }

  private Side side(Instrument i, Map<String, Quote> qs, boolean call, double spot, double years) {
    if (i == null) return null;
    Quote q = qs.get(i.key());
    double ltp = q == null ? 0 : q.ltp();
    Greeks.Values g = Greeks.compute(call, spot, i.strike(), years, ltp);
    return new Side(i.key(), i.symbol(), ltp, q == null ? 0 : Math.round(q.changePct() * 100) / 100.0,
        q == null ? 0 : q.oi(), q == null ? 0 : q.volume(), g.iv(), g.delta(), g.gamma(), g.theta(), g.vega());
  }

  private static double closest(Iterable<Double> strikes, double spot) {
    double best = 0, diff = Double.MAX_VALUE;
    for (double k : strikes) {
      if (Math.abs(k - spot) < diff) {
        diff = Math.abs(k - spot);
        best = k;
      }
    }
    return best;
  }

  /** Strike where option writers would pay out the least at expiry. */
  private static double maxPain(Map<Double, long[]> oi) {
    double best = 0, least = Double.MAX_VALUE;
    for (double settle : oi.keySet()) {
      double pain = 0;
      for (Map.Entry<Double, long[]> e : oi.entrySet()) {
        double k = e.getKey();
        pain += Math.max(0, settle - k) * e.getValue()[0] + Math.max(0, k - settle) * e.getValue()[1];
      }
      if (pain < least) {
        least = pain;
        best = settle;
      }
    }
    return best;
  }
}
