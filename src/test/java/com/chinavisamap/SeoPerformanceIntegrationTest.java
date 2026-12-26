package com.chinavisamap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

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
}
