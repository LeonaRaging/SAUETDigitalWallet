package sa.uet.digitalwallet_system.adapter.in.web.ratelimit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserRateLimiterTest {

    @Test
    void rejectsAfterLimitAndCountsEachUserSeparately() {
        UserRateLimiter limiter = new UserRateLimiter(3);

        assertTrue(limiter.tryAcquire(1L));
        assertTrue(limiter.tryAcquire(1L));
        assertTrue(limiter.tryAcquire(1L));
        assertFalse(limiter.tryAcquire(1L));

        assertTrue(limiter.tryAcquire(2L));
    }
}
