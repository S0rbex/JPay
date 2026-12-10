package ukma.jpay.scheduling;

import java.time.Instant;
import java.time.LocalDate;

/** The daily summary job's latest count of one day's payments. */
public record DailySummary(LocalDate date, long payments, long succeeded, long failed, Instant computedAt) {
}
