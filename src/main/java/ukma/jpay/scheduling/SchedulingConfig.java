package ukma.jpay.scheduling;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on {@code @Scheduled} support for the background jobs in this module. Only for the running server: a
 * one-off console command (for example {@code create-admin}) starts the application without a web server and
 * must not run jobs.
 */
@Configuration
@EnableScheduling
@ConditionalOnWebApplication
class SchedulingConfig {
}
