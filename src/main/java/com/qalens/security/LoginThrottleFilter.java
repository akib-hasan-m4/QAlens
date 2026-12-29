package com.qalens.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.OptionalLong;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs just before the password check and refuses the attempt when {@link LoginThrottle} says so, whether or not the
 * password is right or the account exists. The address is the connection's own; X-Forwarded-For is not read, because
 * a client can put anything in it. Not a {@code @Component}: it belongs to the security chain only.
 */
public class LoginThrottleFilter extends OncePerRequestFilter {

    private static final String ATTEMPT = LoginThrottleFilter.class.getName() + ".attempt";

    private final RequestMatcher loginRequest =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/login");
    private final LoginThrottle throttle;

    public LoginThrottleFilter(LoginThrottle throttle) {
        this.throttle = throttle;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !loginRequest.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        OptionalLong attempt = throttle.begin(request.getParameter("email"), request.getRemoteAddr());
        if (attempt.isEmpty()) {
            response.sendRedirect(request.getContextPath() + "/login?locked");
            return;
        }
        request.setAttribute(ATTEMPT, attempt.getAsLong());
        chain.doFilter(request, response);
    }

    /** Called once the password is accepted: the attempt no longer counts as a failure. */
    void succeeded(HttpServletRequest request) {
        if (request.getAttribute(ATTEMPT) instanceof Long id) {
            throttle.succeeded(id);
        }
    }
}
