package sa.uet.digitalwallet_system.adapter.in.web.ratelimit;

import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Per-user rate limiter (I4). Each user gets their own bucket of {@code perSecond}
 * permits that refills every second.
 */

@Component

public class UserRateLimiter {

    private final RateLimiterRegistry registry;

    public UserRateLimiter(@Value("${app.ratelimit.per-second}") int perSecond) {
        RateLimiterConfig config = RateLimiterConfig.custom()
                .limitForPeriod(perSecond)                 // permits per period
                .limitRefreshPeriod(Duration.ofSeconds(1)) // period = 1 s
                .timeoutDuration(Duration.ZERO)            // out of permits -> reject immediately
                .build();

        this.registry = RateLimiterRegistry.of(config);
    }

    /** true = allowed; false = this user has used up their permits for the current second. */

    public boolean tryAcquire(Long userId) {
        return registry.rateLimiter("user-" + userId).acquirePermission();
    }
}
