package ukma.jpay.scheduling;

import java.time.Instant;

/**
 * A provider's latest health snapshot: how many payment attempts it got between {@code windowStart} and
 * {@code computedAt}, and how many of them failed.
 */
public record ProviderHealth(String providerId, long attempts, long failed, Instant windowStart, Instant computedAt) {
}
