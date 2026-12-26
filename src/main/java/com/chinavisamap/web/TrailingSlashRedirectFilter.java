package com.chinavisamap.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Keep indexable document URLs on the no-trailing-slash form used by the sitemap. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class TrailingSlashRedirectFilter extends OncePerRequestFilter {
    private static final Set<String> EXACT_PAGES = new HashSet<>(Arrays.asList(
            "/articles/", "/cities/", "/about/", "/visa-guide/", "/transit-check/", "/transit-ports/"
    ));
    private static final String[] PREFIXES = {
            "/articles/", "/country/", "/city/", "/routes/", "/ja/", "/ko/", "/th/"
    };

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String method = request.getMethod();
        String contextPath = request.getContextPath();
        String uri = request.getRequestURI();
        String path = contextPath.isEmpty() ? uri : uri.substring(contextPath.length());
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            chain.doFilter(request, response);
            return;
        }
        if (!path.endsWith("/") || !isPublicPage(path)) {
            chain.doFilter(request, response);
            return;
        }

        String query = request.getQueryString();
        response.setStatus(HttpServletResponse.SC_MOVED_PERMANENTLY);
        response.setHeader("Location", contextPath + path.substring(0, path.length() - 1)
                + (query == null ? "" : "?" + query));
        response.setHeader("Cache-Control", "public, max-age=3600");
    }

    private boolean isPublicPage(String path) {
        if (EXACT_PAGES.contains(path)) return true;
        for (String prefix : PREFIXES) {
            if (path.startsWith(prefix) && path.length() > prefix.length()) return true;
        }
        return false;
    }
}
