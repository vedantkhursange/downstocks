package com.downstocks.options;

/** Black–Scholes price, implied volatility and Greeks for European options. */
public final class Greeks {
  private Greeks() {}

  public record Values(double iv, double delta, double gamma, double theta, double vega) {}

  public static final double RATE = 0.065;

  public static Values compute(boolean call, double spot, double strike, double years, double price) {
    if (spot <= 0 || strike <= 0 || years <= 0 || price <= 0) return new Values(0, 0, 0, 0, 0);
    double iv = impliedVol(call, spot, strike, years, price);
    if (iv <= 0) return new Values(0, call ? (spot > strike ? 1 : 0) : (spot < strike ? -1 : 0), 0, 0, 0);
    double sq = Math.sqrt(years);
    double d1 = (Math.log(spot / strike) + (RATE + iv * iv / 2) * years) / (iv * sq);
    double d2 = d1 - iv * sq;
    double pdf = Math.exp(-d1 * d1 / 2) / Math.sqrt(2 * Math.PI);
    double delta = call ? cdf(d1) : cdf(d1) - 1;
    double gamma = pdf / (spot * iv * sq);
    double thetaYear = -spot * pdf * iv / (2 * sq)
        - (call ? 1 : -1) * RATE * strike * Math.exp(-RATE * years) * cdf(call ? d2 : -d2);
    double vega = spot * pdf * sq / 100;
    return new Values(round(iv * 100, 2), round(delta, 4), round(gamma, 5), round(thetaYear / 365, 2), round(vega, 2));
  }

  public static double price(boolean call, double s, double k, double t, double vol) {
    double sq = Math.sqrt(t);
    double d1 = (Math.log(s / k) + (RATE + vol * vol / 2) * t) / (vol * sq);
    double d2 = d1 - vol * sq;
    return call ? s * cdf(d1) - k * Math.exp(-RATE * t) * cdf(d2) : k * Math.exp(-RATE * t) * cdf(-d2) - s * cdf(-d1);
  }

  /** Bisection on volatility between 1% and 400%. Returns 0 if the price is below intrinsic value. */
  static double impliedVol(boolean call, double s, double k, double t, double target) {
    double lo = 0.01, hi = 4.0;
    if (price(call, s, k, t, lo) > target) return 0;
    if (price(call, s, k, t, hi) < target) return hi;
    for (int i = 0; i < 80; i++) {
      double mid = (lo + hi) / 2;
      if (price(call, s, k, t, mid) > target) hi = mid;
      else lo = mid;
    }
    return (lo + hi) / 2;
  }

  /** Standard normal CDF (Abramowitz–Stegun 7.1.26). */
  static double cdf(double x) {
    double t = 1 / (1 + 0.2316419 * Math.abs(x));
    double d = 0.3989423 * Math.exp(-x * x / 2);
    double p = d * t * (0.3193815 + t * (-0.3565638 + t * (1.781478 + t * (-1.821256 + t * 1.330274))));
    return x >= 0 ? 1 - p : p;
  }

  private static double round(double v, int places) {
    double f = Math.pow(10, places);
    return Math.round(v * f) / f;
  }
}
