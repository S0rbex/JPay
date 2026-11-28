package ukma.jpay.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Logs a breakdown of payments by status at a fixed rate.
 */
@Component
class PaymentReportJob {

    private static final Logger log = LoggerFactory.getLogger(PaymentReportJob.class);

    private final JdbcClient jdbc;

    PaymentReportJob(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(
            fixedRateString = "${jpay.scheduling.payment-report.rate:PT30S}",
            initialDelayString = "${jpay.scheduling.initial-delay:PT1M}")
    public void report() {
        log.info("Payment status report: {}", buildReport());
    }

    String buildReport() {
        List<Map<String, Object>> rows = jdbc
                .sql("SELECT status, count(*) AS cnt FROM payments GROUP BY status ORDER BY status")
                .query().listOfRows();
        if (rows.isEmpty()) {
            return "no payments";
        }
        return rows.stream()
                .map(row -> row.get("status") + "=" + row.get("cnt"))
                .collect(Collectors.joining(", "));
    }
}
