package sa.uet.digitalwallet_system.adapter.in.web.ratelimit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitFilterTest {

    private final RateLimitFilter filter = new RateLimitFilter(new UserRateLimiter(2));

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletResponse send() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/wallets/me"), response, new MockFilterChain());
        return response;
    }

    @Test
    void authenticatedUserOverLimitGets429() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(1L, null, List.of()));

        assertEquals(200, send().getStatus());
        assertEquals(200, send().getStatus());

        MockHttpServletResponse rejected = send();
        assertEquals(429, rejected.getStatus());
        assertEquals("1", rejected.getHeader("Retry-After"));
        assertTrue(rejected.getContentAsString().contains("Rate limit exceeded"));
    }

    @Test
    void anonymousRequestsAreNotLimited() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertEquals(200, send().getStatus());
        }
    }
}
