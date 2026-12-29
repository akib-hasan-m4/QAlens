package com.qalens.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.savedrequest.DefaultSavedRequest;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;

/**
 * Sends the user back to the page they asked for before signing in, or to their organisation's home. Only a page
 * inside their own organisation is accepted, and only its path and query are used, never its host, so the redirect
 * cannot leave the application.
 */
public class LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final RequestCache requestCache;
    private final LoginThrottleFilter throttle;

    public LoginSuccessHandler(RequestCache requestCache, LoginThrottleFilter throttle) {
        this.requestCache = requestCache;
        this.throttle = throttle;
    }

    /** Remembers page views only: a form post cannot be replayed, and an HTMX fragment is not a page. */
    public static RequestCache pageRequestCache() {
        HttpSessionRequestCache cache = new HttpSessionRequestCache();
        cache.setRequestMatcher(request -> "GET".equals(request.getMethod())
                && request.getHeader("HX-Request") == null
                && request.getHeader("X-Requested-With") == null
                && request.getRequestURI().startsWith(request.getContextPath() + "/o/"));
        return cache;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        throttle.succeeded(request);
        String home = "/o/" + ((QalensUserDetails) authentication.getPrincipal()).getOrgSlug() + "/";
        String target = savedPage(request, response, home);
        requestCache.removeRequest(request, response);
        var redirect = new SimpleUrlAuthenticationSuccessHandler(target);
        redirect.setAlwaysUseDefaultTargetUrl(true);
        redirect.onAuthenticationSuccess(request, response, authentication);
    }

    private String savedPage(HttpServletRequest request, HttpServletResponse response, String home) {
        if (!(requestCache.getRequest(request, response) instanceof DefaultSavedRequest saved)) {
            return home;
        }
        // the redirect adds the context path again
        String path = saved.getRequestURI().substring(request.getContextPath().length());
        if (!path.startsWith(home)) {
            return home;
        }
        return saved.getQueryString() == null ? path : path + "?" + saved.getQueryString();
    }
}
