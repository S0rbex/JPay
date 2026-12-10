package ukma.jpay.admin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ukma.jpay.payments.service.PaymentService;

import java.time.Duration;

/**
 * What the admin panel's side bar shows next to its links. Templates use it by name, like {@code @ui}:
 * {@code ${@adminNav.stuckCount()}}.
 */
@Component("adminNav")
public class AdminNav {

    private final PaymentService paymentService;
    private final Duration stuckAfter;

    public AdminNav(PaymentService paymentService,
                    @Value("${jpay.scheduling.stale-monitor.threshold:PT30M}") Duration stuckAfter) {
        this.paymentService = paymentService;
        this.stuckAfter = stuckAfter;
    }

    /** Payments that have waited for their provider too long: the number on the Payments link. */
    public long stuckCount() {
        return paymentService.countStuck(stuckAfter);
    }
}
