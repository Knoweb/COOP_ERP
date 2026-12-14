package lk.coopfed.knoweb.kernel.internal.web;

import java.time.Duration;
import java.time.Instant;

/**
 * A bucket that refills continuously up to {@code capacity} per {@code window}: a client or
 * device that sent nothing for one window has its full allowance again, and passing {@code capacity}
 * on each call lets a configuration change take effect immediately.
 */
public final class TokenBucket {

    private double tokens = Double.NaN; // full on first use
    private Instant last;

    public TokenBucket(Instant now) {
        this.last = now;
    }

    public void refill(Instant now, double capacity, Duration window) {
        if (Double.isNaN(tokens)) {
            tokens = capacity;
        }
        long elapsedNanos = Math.max(0, Duration.between(last, now).toNanos());
        double perNano = capacity / window.toNanos();
        tokens = Math.min(capacity, tokens + elapsedNanos * perNano);
        last = now.isAfter(last) ? now : last;
    }

    /** Zero when {@code amount} is available now, else how long until it will be. */
    public Duration waitFor(double amount, double capacity, Duration window) {
        if (tokens >= amount) {
            return Duration.ZERO;
        }
        double perNano = capacity / window.toNanos();
        return Duration.ofNanos((long) Math.ceil((amount - tokens) / perNano));
    }

    public void take(double amount) {
        tokens -= amount;
    }
}
