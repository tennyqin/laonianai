package com.chinavisamap.web;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Allow a shared cache to retain public, indexable HTML for a short period.
 * APIs and redirects keep their controller-provided no-store policy, and
 * filtered/no-index result pages keep Spring Security's default no-store.
 */
@Component
public class PublicHtmlCacheInterceptor implements HandlerInterceptor {
    public static final String CACHE_CONTROL =
            "public, max-age=60, s-maxage=600, stale-while-revalidate=86400";

    private static final Set<String> PUBLIC_VIEWS = new HashSet<>(Arrays.asList(
            "index", "articles-list", "articles-detail", "cities", "city", "route",
            "country-home", "country-detail", "country-guide", "visa-guide",
            "transit-check", "transit-ports", "about", "privacy", "terms", "contact"
    ));

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response,
                           Object handler, ModelAndView mav) {
        if (mav == null || !PUBLIC_VIEWS.contains(mav.getViewName())) return;
        if (!"GET".equalsIgnoreCase(request.getMethod()) && !"HEAD".equalsIgnoreCase(request.getMethod())) return;
        if (response.getStatus() != HttpServletResponse.SC_OK) return;
        if (Boolean.TRUE.equals(mav.getModel().get("noIndex"))) return;

        response.setHeader("Cache-Control", CACHE_CONTROL);
        response.setHeader("Pragma", "public");
        response.setDateHeader("Expires", System.currentTimeMillis() + 60_000L);
    }
}
