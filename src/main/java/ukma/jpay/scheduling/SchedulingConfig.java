package ukma.jpay.scheduling;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on {@code @Scheduled} support for the background jobs in this module.
 */
@Configuration
@EnableScheduling
class SchedulingConfig {
}
