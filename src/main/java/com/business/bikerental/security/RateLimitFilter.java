package com.business.bikerental.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Throttles credential-guessing surfaces (login, register, refresh, password change) per client IP.
 * Client IP comes from request.getRemoteAddr(); behind Nginx/ALB the app runs with forward-headers-strategy=framework so this is
 * the real client address. Make sure ONLY your proxy can reach the app, or X-Forwarded-For can be spoofed to dodge the limit.
 */
public class RateLimitFilter extends OncePerRequestFilter {
    private final FixedWindowLimiter limiter;

    public RateLimitFilter(FixedWindowLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String p = request.getRequestURI();
        return !(p.startsWith("/api/v1/auth/") || p.equals("/api/v1/users/me/password"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (limiter.tryAcquire(request.getRemoteAddr())) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(limiter.windowSeconds()));
        response.setContentType("application/json");
        response.getWriter().write("{\"success\":false,\"error\":{\"code\":\"TOO_MANY_REQUESTS\",\"message\":\"Too many attempts. Please wait a minute and try again.\"}}");
    }
}
