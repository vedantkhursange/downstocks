package com.downstocks.trading;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Spring Data repositories for the trading entities. Apart from the matching engine's scans, every method is scoped to one user. */
public final class Repos {
  private Repos() {}

  public interface Orders extends JpaRepository<PaperOrder, Long> {
    /** All users' working orders, for the matching engine. */
    List<PaperOrder> findByStatusInOrderByIdAsc(Collection<OrderStatus> statuses);

    List<PaperOrder> findByUserIdAndStatusInOrderByIdAsc(Long userId, Collection<OrderStatus> statuses);

    List<PaperOrder> findByUserIdAndTradeDateOrderByIdDesc(Long userId, LocalDate date);

    List<PaperOrder> findByGroupId(String groupId);

    List<PaperOrder> findTop200ByUserIdOrderByIdDesc(Long userId);

    /** Stop-loss orders, for the coach to check whether a trade was protected. */
    List<PaperOrder> findByUserIdAndOrderTypeInOrderByIdAsc(Long userId, Collection<OrderType> types);

    Optional<PaperOrder> findByIdAndUserId(Long id, Long userId);

    long countByCreatedAtAfter(java.time.Instant t);
  }

  public interface Trades extends JpaRepository<Trade, Long> {
    List<Trade> findByUserIdOrderByIdAsc(Long userId);

    List<Trade> findByUserIdAndTradeDateOrderByIdDesc(Long userId, LocalDate date);

    List<Trade> findByGroupIdOrderByIdAsc(String groupId);

    List<Trade> findByUserIdAndInstrumentKeyOrderByIdAsc(Long userId, String instrumentKey);

    /** Instruments someone holds a non-zero position in, across all users, so their prices keep refreshing. */
    @Query("select distinct t.instrumentKey from Trade t group by t.userId, t.instrumentKey, t.product "
        + "having sum(case when t.side = com.downstocks.trading.Side.BUY then t.qty else -t.qty end) <> 0")
    List<String> openPositionKeys();

    /** Users with an open intraday position (only they need the 15:20 square-off). */
    @Query("select t.userId from Trade t where t.product = com.downstocks.trading.Product.MIS group by t.userId, t.instrumentKey "
        + "having sum(case when t.side = com.downstocks.trading.Side.BUY then t.qty else -t.qty end) <> 0")
    List<Long> usersWithOpenIntraday();
  }

  public interface Accounts extends JpaRepository<Account, Long> {}

  public interface Funds extends JpaRepository<FundTxn, Long> {
    List<FundTxn> findByUserIdOrderByIdDesc(Long userId);
  }
}
