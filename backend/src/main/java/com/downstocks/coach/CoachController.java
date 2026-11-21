package com.downstocks.coach;

import com.downstocks.trading.OrderType;
import com.downstocks.trading.Repos;
import com.downstocks.trading.Side;
import com.downstocks.trading.Trade;
import com.downstocks.user.CurrentUser;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/coach: the Trade Coach report for the logged-in user. */
@RestController
@RequestMapping("/api")
public class CoachController {
  private final Repos.Trades trades;
  private final Repos.Orders orders;
  private final double startingCapital;

  public CoachController(Repos.Trades trades, Repos.Orders orders,
      @Value("${downstocks.starting-funds:100000}") double startingCapital) {
    this.trades = trades;
    this.orders = orders;
    this.startingCapital = startingCapital;
  }

  @GetMapping("/coach")
  public Coach.Report coach() {
    long me = CurrentUser.id();
    List<Trade> fills = trades.findByUserIdOrderByIdAsc(me);
    var stops = orders.findByUserIdAndOrderTypeInOrderByIdAsc(me, List.of(OrderType.SL, OrderType.SLM));
    Map<String, Integer> net = new HashMap<>();
    for (Trade t : fills) net.merge(t.instrumentKey + "|" + t.product, t.side == Side.BUY ? t.qty : -t.qty, Integer::sum);
    int open = (int) net.values().stream().filter(q -> q != 0).count();
    return Coach.review(Coach.trips(fills, stops, startingCapital), startingCapital, open);
  }
}
