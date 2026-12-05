package sa.uet.digitalwallet_system.adapter.in.web.ratelimit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Rejects requests with 429 once an authenticated user exceeds their per-second limit.
 * Not a @Component on purpose: it is added to the Spring Security chain right after
 * JwtAuthenticationFilter in SecurityConfig, so the userId is already known.
 */


public class RateLimitFilter extends OncePerRequestFilter {

    private final UserRateLimiter limiter;

    public RateLimitFilter(UserRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        // JwtAuthenticationFilter sets principal = userId (Long)
        
        if (auth != null && auth.getPrincipal() instanceof Long userId && !limiter.tryAcquire(userId)) {
            response.setStatus(429);
            response.setHeader("Retry-After", "1");
            response.setContentType("application/json");
            response.getWriter().write(
                    "{\"status\":429,\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded\"}"
            );

            return;
        }
        chain.doFilter(request, response);
    }
}
