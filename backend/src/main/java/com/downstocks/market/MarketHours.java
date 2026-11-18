package com.downstocks.market;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** NSE trading hours in IST. Holidays come from the downstocks.holidays setting. */
@Component
public class MarketHours {
  public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  public static final LocalTime OPEN = LocalTime.of(9, 15);
  public static final LocalTime CLOSE = LocalTime.of(15, 30);
  public static final LocalTime SQUARE_OFF = LocalTime.of(15, 20);

  private final boolean alwaysOpen;
  private final Set<LocalDate> holidays;

  public MarketHours(
      @Value("${downstocks.ignore-market-hours:false}") boolean alwaysOpen,
      @Value("${downstocks.holidays:}") String holidays) {
    this.alwaysOpen = alwaysOpen;
    this.holidays = Arrays.stream(holidays.split(","))
        .map(String::trim).filter(s -> !s.isEmpty())
        .map(LocalDate::parse).collect(Collectors.toSet());
  }

  public ZonedDateTime now() {
    return ZonedDateTime.now(IST);
  }

  public LocalDate today() {
    return now().toLocalDate();
  }

  public boolean isTradingDay(LocalDate d) {
    return d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY && !holidays.contains(d);
  }

  public boolean isOpen() {
    if (alwaysOpen) return true;
    ZonedDateTime n = now();
    LocalTime t = n.toLocalTime();
    return isTradingDay(n.toLocalDate()) && !t.isBefore(OPEN) && t.isBefore(CLOSE);
  }

  public boolean alwaysOpen() {
    return alwaysOpen;
  }

  /** Current session label for the UI. */
  public String status() {
    if (alwaysOpen) return "PRACTICE";
    ZonedDateTime n = now();
    if (!isTradingDay(n.toLocalDate())) return "CLOSED";
    LocalTime t = n.toLocalTime();
    if (t.isBefore(LocalTime.of(9, 0))) return "CLOSED";
    if (t.isBefore(OPEN)) return "PRE_OPEN";
    if (t.isBefore(CLOSE)) return "OPEN";
    return "CLOSED";
  }
}
