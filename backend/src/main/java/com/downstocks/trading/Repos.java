package com.downstocks.trading;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repositories for the trading entities. */
public final class Repos {
  private Repos() {}

  public interface Orders extends JpaRepository<PaperOrder, Long> {
    List<PaperOrder> findByStatusInOrderByIdAsc(Collection<OrderStatus> statuses);

    List<PaperOrder> findByTradeDateOrderByIdDesc(LocalDate date);

    List<PaperOrder> findByGroupId(String groupId);

    List<PaperOrder> findTop200ByOrderByIdDesc();
  }

  public interface Trades extends JpaRepository<Trade, Long> {
    List<Trade> findAllByOrderByIdAsc();

    List<Trade> findByTradeDateOrderByIdDesc(LocalDate date);

    List<Trade> findByGroupIdOrderByIdAsc(String groupId);

    List<Trade> findByInstrumentKeyOrderByIdAsc(String instrumentKey);
  }

  public interface Accounts extends JpaRepository<Account, Long> {}

  public interface Funds extends JpaRepository<FundTxn, Long> {
    List<FundTxn> findAllByOrderByIdDesc();
  }
}
