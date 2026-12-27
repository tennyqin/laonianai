package com.chinavisamap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SeoPerformanceIntegrationTest {
    private static final String PUBLIC_CACHE =
            "public, max-age=60, s-maxage=600, stale-while-revalidate=86400";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;

    @Test void publicCanonicalPagesAdvertiseShortLivedSharedCaching() throws Exception {
        for (String path : Arrays.asList(
                "/?lang=en", "/?lang=zh", "/articles?lang=en", "/articles?lang=en&page=2",
                "/articles/calculate-visafree-stay-days-china?lang=en", "/country/us?lang=en",
                "/country/us/transit?lang=en", "/cities?lang=en", "/city/shanghai?lang=en",
                "/routes/shanghai-suzhou-hangzhou?lang=en", "/visa-guide?lang=en",
                "/transit-check?lang=en", "/transit-ports?lang=en", "/about?lang=en",
                "/ja/china-visa/japan")) {
            MvcResult result = mvc.perform(get(URI.create(path)))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", PUBLIC_CACHE))
                    .andExpect(header().string("Pragma", "public"))
                    .andReturn();
            assertFalse(result.getResponse().getHeader("Expires").equals("0"), path);
        }
    }

    @Test void searchFiltersApisRedirectsAndMissingPagesAreNeverPubliclyCached() throws Exception {
        for (String path : Arrays.asList(
                "/?lang=en&keyword=passport", "/articles?lang=en&keyword=passport",
                "/articles?lang=en&category=country-visa-guides", "/articles?lang=en&city=guilin",
                "/articles?lang=en&page=999", "/does-not-exist")) {
            MvcResult result = mvc.perform(get(URI.create(path))).andReturn();
            String cache = result.getResponse().getHeader("Cache-Control");
            assertNotNull(cache, path);
            assertTrue(cache.contains("no-store"), path + " -> " + cache);
            assertFalse(cache.contains("s-maxage"), path + " -> " + cache);
        }
        for (String path : Arrays.asList(
                "/api/eligibility/au", "/api/city-trip", "/api/transit-check", "/entry-options?country=au")) {
            MvcResult result = mvc.perform(post(path).contentType("application/json").content("{}")).andReturn();
            String cache = result.getResponse().getHeader("Cache-Control");
            assertNotNull(cache, path);
            assertTrue(cache.contains("no-store"), path + " -> " + cache);
        }
        mvc.perform(get("/entry-options").param("country", "au"))
                .andExpect(status().isSeeOther())
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test void homepageHeroUsesRealResponsiveCandidatesWithoutLazyLoading() throws Exception {
        String home = mvc.perform(get("/?lang=en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(home.contains("srcset=\"/cities/zhangjiajie-card.webp 576w, "
                + "/cities/zhangjiajie-768.webp 768w, /cities/zhangjiajie-960.webp 960w, "
                + "/cities/zhangjiajie-1024.webp 1024w, /cities/zhangjiajie.webp 1152w\""));
        assertTrue(home.contains("sizes=\"(max-width: 760px) 100vw, 65vw\""));
        assertTrue(home.contains("fetchpriority=\"high\""));
        assertFalse(home.substring(home.indexOf("/cities/zhangjiajie.webp\""),
                home.indexOf("/cities/zhangjiajie.webp\"") + 200).contains("loading=\"lazy\""));
        for (String asset : Arrays.asList(
                "/cities/zhangjiajie-card.webp", "/cities/zhangjiajie-768.webp",
                "/cities/zhangjiajie-960.webp", "/cities/zhangjiajie-1024.webp",
                "/cities/zhangjiajie.webp")) {
            mvc.perform(get(asset)).andExpect(status().isOk());
        }
    }

    @Test void trailingSlashDocumentUrlsRedirectOnceToTheSitemapForm() throws Exception {
        for (String[] pair : new String[][]{
                {"/country/us/?lang=en", "/country/us?lang=en"},
                {"/country/us/transit/?lang=en", "/country/us/transit?lang=en"},
                {"/articles/?lang=en&page=2", "/articles?lang=en&page=2"},
                {"/articles/calculate-visafree-stay-days-china/?lang=en", "/articles/calculate-visafree-stay-days-china?lang=en"},
                {"/city/shanghai/?lang=en&country=us", "/city/shanghai?lang=en&country=us"},
                {"/cities/?lang=en", "/cities?lang=en"},
                {"/about/?lang=en", "/about?lang=en"},
                {"/visa-guide/?lang=en", "/visa-guide?lang=en"},
                {"/ja/china-visa/japan/", "/ja/china-visa/japan"}
        }) {
            mvc.perform(get(URI.create("https://chinavisamap.com" + pair[0])))
                    .andExpect(status().isMovedPermanently())
                    .andExpect(header().string("Location", pair[1]));
        }
        mvc.perform(get(URI.create("https://www.chinavisamap.com/country/us/?lang=en")))
                .andExpect(status().is(308))
                .andExpect(header().string("Location", "https://chinavisamap.com/country/us?lang=en"));
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/api/eligibility/au/")).andExpect(status().is4xxClientError());
    }

    @Test void analyticsSdkAndPrimaryFormsDoNotWaitForJavaScriptToAppear() throws Exception {
        String home = mvc.perform(get("/?lang=en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(home.contains("function scheduleSdk()"));
        assertTrue(home.contains("function scheduleBaidu()"));
        assertTrue(home.contains("requestIdleCallback"));
        assertTrue(home.contains("addEventListener('load', scheduleSdk, { once: true })"));
        assertFalse(home.contains("id=\"open-plan\" type=\"button\" hidden"));
        mvc.perform(get("/brand-512.png")).andExpect(status().isOk());

        assertTrue(mvc.perform(get("/transit-check").param("lang", "en"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
                .contains("<form id=\"short-connection\"><div class=\"trip-grid\">"));
        assertTrue(mvc.perform(get("/transit-ports").param("lang", "en"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)
                .contains("<div id=\"port-search\">"));
        String country = mvc.perform(get("/country/us").param("lang", "en"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(country.contains("<form id=\"trip-form\">"));
        assertFalse(country.contains("id=\"trip-form\" hidden"));
        String guide = mvc.perform(get("/ja/china-visa/japan"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(guide.contains("<form id=\"country-guide-form\""));
        assertFalse(guide.contains("id=\"country-guide-form\" hidden"));
    }

    @Test void articleAndLocalizedGuideStructuredDataAreComplete() throws Exception {
        MvcResult articlePage = mvc.perform(get("/articles/hotel-booking-proof-china-visafree").param("lang", "en"))
                .andExpect(status().isOk()).andReturn();
        JsonNode graph = objectMapper.readTree(String.valueOf(
                articlePage.getModelAndView().getModel().get("structuredData"))).path("@graph");
        JsonNode article = null;
        JsonNode breadcrumb = null;
        for (JsonNode node : graph) {
            if ("Article".equals(node.path("@type").asText())) article = node;
            if ("BreadcrumbList".equals(node.path("@type").asText())) breadcrumb = node;
        }
        assertNotNull(article);
        assertEquals("https://chinavisamap.com/share-cover.jpg", article.path("image").asText());
        assertEquals("https://chinavisamap.com/brand-512.png", article.path("publisher").path("logo").path("url").asText());
        assertEquals(512, article.path("publisher").path("logo").path("width").asInt());
        assertEquals(512, article.path("publisher").path("logo").path("height").asInt());
        assertNotNull(breadcrumb);
        assertEquals(3, breadcrumb.path("itemListElement").size());

        MvcResult localizedPage = mvc.perform(get("/ja/china-visa/japan"))
                .andExpect(status().isOk()).andReturn();
        JsonNode localizedGraph = objectMapper.readTree(String.valueOf(
                localizedPage.getModelAndView().getModel().get("structuredData"))).path("@graph");
        boolean hasWebPage = false;
        boolean hasLocalizedBreadcrumb = false;
        for (JsonNode node : localizedGraph) {
            if ("WebPage".equals(node.path("@type").asText())) {
                hasWebPage = true;
                assertEquals("ja", node.path("inLanguage").asText());
            }
            if ("BreadcrumbList".equals(node.path("@type").asText())) hasLocalizedBreadcrumb = true;
        }
        assertTrue(hasWebPage && hasLocalizedBreadcrumb);
        String html = localizedPage.getResponse().getContentAsString(StandardCharsets.UTF_8);
        String header = html.substring(html.indexOf("<header"), html.indexOf("</header>"));
        assertTrue(header.contains("href=\"/country/jp?lang=en\""));
        assertTrue(header.contains("href=\"/country/jp?lang=zh\""));
    }
}
