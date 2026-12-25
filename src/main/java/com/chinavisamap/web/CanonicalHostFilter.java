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

/** Collapse the public www alias without changing locales, campaign parameters or POST methods. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class CanonicalHostFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!"www.chinavisamap.com".equalsIgnoreCase(request.getServerName())) {
            chain.doFilter(request, response);
            return;
        }
        String query = request.getQueryString();
        response.setStatus(308);
        response.setHeader("Location", "https://chinavisamap.com" + request.getRequestURI()
                + (query == null ? "" : "?" + query));
    }
}
