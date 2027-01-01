package com.chinavisamap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class LegalPagesIntegrationTest {
    @Autowired MockMvc mvc;

    @Test void privacyTermsAndContactPagesRenderInBothLanguagesAndAreIndexable() throws Exception {
        for (String route : Arrays.asList("privacy", "terms", "contact")) {
            for (String lang : Arrays.asList("en", "zh")) {
                String html = mvc.perform(get("/" + route).param("lang", lang))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                String canonical = "https://chinavisamap.com/" + route + "?lang=" + lang;
                assertTrue(html.contains("rel=\"canonical\" href=\"" + canonical + "\""), route + " canonical");
                assertTrue(html.contains("hreflang=\"en\" href=\"https://chinavisamap.com/" + route + "?lang=en\""), route);
                assertTrue(html.contains("hreflang=\"zh\" href=\"https://chinavisamap.com/" + route + "?lang=zh\""), route);
                assertTrue(html.contains("name=\"robots\" content=\"index,follow\""), route);
                assertTrue(html.contains("/privacy?lang=" + lang), route);
                assertTrue(html.contains("/terms?lang=" + lang), route);
                assertTrue(html.contains("/contact?lang=" + lang), route);
                assertFalse(html.contains("id=\"contact-link\""), "Old footer click handler should be gone");
                if (!"contact".equals(route)) {
                    assertTrue(html.contains("datetime=\"2027-01-01\""), route);
                }
            }
        }

        String privacy = mvc.perform(get("/privacy").param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(privacy.contains("Privacy Policy"));
        assertTrue(privacy.contains("Google Analytics 4"));
        assertTrue(privacy.contains("Baidu Analytics"));
        assertTrue(privacy.contains("Google AdSense"));
        assertTrue(privacy.contains("mailto:tennyqin1988@gmail.com"));
        assertTrue(privacy.contains("privacy requests"));
        assertTrue(privacy.contains("Personal Information Protection Law"));

        String terms = mvc.perform(get("/terms").param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(terms.contains("Terms of Use and Disclaimer"));
        assertTrue(terms.contains("not a government website"));
        assertTrue(terms.contains("not a guarantee of a visa"));
        assertTrue(terms.contains("mailto:tennyqin1988@gmail.com"));

        String contact = mvc.perform(get("/contact").param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(contact.contains("Contact ChinaVisaMap"));
        assertTrue(contact.contains("mailto:tennyqin1988@gmail.com"));
        assertTrue(contact.contains("Do not email passport numbers"));

        String sitemap = mvc.perform(get("/sitemap.xml")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        for (String route : Arrays.asList("privacy", "terms", "contact")) {
            for (String lang : Arrays.asList("en", "zh")) {
                assertTrue(sitemap.contains("<loc>https://chinavisamap.com/" + route + "?lang=" + lang + "</loc>"), route);
                assertTrue(sitemap.contains("<loc>https://chinavisamap.com/" + route + "?lang=" + lang + "</loc><lastmod>2027-01-01</lastmod>"), route);
            }
        }
    }
}
