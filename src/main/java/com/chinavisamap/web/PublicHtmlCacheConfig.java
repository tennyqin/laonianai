package com.chinavisamap.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class PublicHtmlCacheConfig implements WebMvcConfigurer {
    private final PublicHtmlCacheInterceptor publicHtmlCacheInterceptor;

    public PublicHtmlCacheConfig(PublicHtmlCacheInterceptor publicHtmlCacheInterceptor) {
        this.publicHtmlCacheInterceptor = publicHtmlCacheInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(publicHtmlCacheInterceptor);
    }
}
