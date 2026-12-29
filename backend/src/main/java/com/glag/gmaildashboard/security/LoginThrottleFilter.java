package com.glag.gmaildashboard.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/** Refuses login attempts, even correct ones, from an address that got the password wrong too often. */
class LoginThrottleFilter extends HttpFilter {
    private final transient LoginAttempts attempts = new LoginAttempts(System::currentTimeMillis);

    @Override
    protected void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String credentials = request.getHeader("Authorization");
        if (credentials == null || request.getDispatcherType() != DispatcherType.REQUEST) {
            chain.doFilter(request, response);
            return;
        }

        String address = clientAddress(request);
        long seconds = attempts.blockedSeconds(address);
        if (seconds > 0) {
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(seconds));
            response.setHeader("Cache-Control", "no-store");
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"message\":\"Trop de mots de passe incorrects. Réessayez dans "
                    + (seconds + 59) / 60 + " min.\"}");
            return;
        }

        chain.doFilter(request, response);
        if (response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
            attempts.failed(address, credentials);
        } else {
            attempts.succeeded(address);
        }
    }

    /** Railway's proxy sets X-Real-IP itself. X-Forwarded-For is not used: a visitor can fake it. */
    private String clientAddress(HttpServletRequest request) {
        String real = request.getHeader("X-Real-IP");
        return real == null || real.isBlank() ? request.getRemoteAddr() : real.trim();
    }
}
