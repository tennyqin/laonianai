package com.chinavisamap;

import com.chinavisamap.entity.CountryPolicy;
import com.chinavisamap.service.PolicyRuleEngine;
import com.chinavisamap.service.SiteMetadataService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.*;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class TrafficOptimizationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired PolicyRuleEngine rules;
    @Autowired SiteMetadataService metadata;

    @Test void nativeSelectionUsesCanonicalInternalRoutesAndLimitsDateCalculation() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            mvc.perform(get("/entry-options").param("country", "australia").param("lang", lang))
                .andExpect(status().isSeeOther())
                .andExpect(header().string("Location", "/country/au?lang=" + lang + "&entryMode=auto#eligibility-checker"))
                .andExpect(header().string("X-Robots-Tag", "noindex"))
                .andExpect(header().string("Cache-Control", "no-store"));
            boolean direct = rules.policyAvailableToday("au", "unilateral");
            mvc.perform(get("/entry-options").param("country", "au").param("task", "dates").param("lang", lang))
                .andExpect(status().isSeeOther()).andExpect(header().string("Location", "/country/au?lang=" + lang
                    + (direct ? "&entryMode=direct#stay-calculator" : "&entryMode=auto#eligibility-checker")));
            for (String country : Arrays.asList("sg", "us", "philippines"))
                mvc.perform(get("/entry-options").param("country", country).param("task", "dates").param("lang", lang))
                    .andExpect(status().isSeeOther()).andExpect(header().string("Location", "/country/" + country + "?lang=" + lang + "&entryMode=auto#eligibility-checker"));
            mvc.perform(get("/entry-options").param("country", "other").param("lang", lang))
                .andExpect(status().isSeeOther()).andExpect(header().string("Location", "/transit-check?lang=" + lang));
        }
        for (String country : Arrays.asList("", "unknown", "//example.com", "au?lang=zh", "../us", "au\r\nLocation: https://example.com"))
            mvc.perform(get("/entry-options").param("country", country)).andExpect(status().isBadRequest());
        mvc.perform(get("/entry-options")).andExpect(status().isBadRequest());
    }

    @Test void genericArticlesAndGuideExposeTheSameCompleteNationalityChoiceAsHome() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            Map<String,Object> home = model("/", lang);
            Set<String> homeCountries = codes(home.get("checkerCountries"));
            assertTrue(homeCountries.size() > 60);
            assertEquals(8, codes(home.get("featuredCountries")).size());
            for (String path : Arrays.asList("/articles/calculate-visafree-stay-days-china", "/articles/hotel-booking-proof-china-visafree", "/visa-guide")) {
                MvcResult page = mvc.perform(get(path).param("lang", lang)).andExpect(status().isOk()).andReturn();
                assertEquals(homeCountries, codes(page.getModelAndView().getModel().get("checkerCountries")), path);
                String html = page.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(html.contains("action=\"/entry-options\""));
                assertTrue(html.contains("value=\"other\""));
                if (path.equals("/visa-guide")) assertTrue(html.contains("guide-faq"));
            }
        }
    }

    @Test void nationalityPickersLeadWithTheFeaturedPassportsAndKeepTheFullList() throws Exception {
        List<String> expected = Arrays.asList("us", "au", "gb", "jp", "canada", "korea", "indonesia", "france");
        for (String lang : Arrays.asList("en", "zh")) {
            for (String path : Arrays.asList("/", "/articles/hotel-booking-proof-china-visafree", "/visa-guide")) {
                MvcResult result = mvc.perform(get(path).param("lang", lang)).andExpect(status().isOk()).andReturn();
                Map<String, Object> model = result.getModelAndView().getModel();
                List<String> codes = new ArrayList<>();
                for (Object raw : (List<?>) model.get("checkerCountries")) codes.add(String.valueOf(((Map<?, ?>) raw).get("code")));
                assertEquals(expected, codes.subList(0, expected.size()), path);
                assertEquals(108, codes.size(), path);
                assertEquals(new HashSet<>(expected), model.get("popularCountryCodes"), path);
                String html = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(html.contains(lang.equals("zh") ? "热门护照" : "Popular passports"), path);
                assertTrue(html.contains(lang.equals("zh") ? "全部国家和地区" : "All countries and regions"), path);
                assertEquals(1, html.split("id=\"" + (path.equals("/") ? "passport-country" : path.equals("/visa-guide") ? "visa-passport-country" : "article-passport-country") + "\"", -1).length - 1);
            }
        }
    }

    @Test void philippinePresentationCannotAdvertiseUnavailableTransitAndSchemaMatchesFinalSeo() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            for (String code : Arrays.asList("canada", "philippines", "kazakhstan")) {
                Map<String,Object> m = model("/country/" + code, lang);
                JsonNode graph = mapper.readTree(String.valueOf(m.get("structuredData"))).get("@graph");
                JsonNode web = null;
                for (JsonNode node : graph) if ("WebPage".equals(node.path("@type").asText())) web = node;
                assertNotNull(web);
                assertEquals(m.get("countrySeoTitle" + (lang.equals("en") ? "En" : "Zh")), web.path("name").asText(), code);
                assertEquals(metadata.pageLastModified("/country/" + code), web.path("dateModified").asText(), code);
                if (code.equals("philippines")) {
                    assertEquals(Collections.singletonList("hainan"), m.get("availableTypes"));
                    Map<?,?> intent = (Map<?,?>)m.get("countryIntent");
                    assertEquals(false, intent.get("transit"));
                    assertTrue(String.valueOf(m.get("countrySeoDescEn")).contains("outside the 240-hour"));
                    assertTrue(String.valueOf(intent.get("faqEn")).contains("No. The Philippines"));
                }
            }
        }
    }

    @Test void priorityFaqsCannotOverrideThaiAndMalaysianTransitExclusions() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            for (String code : Arrays.asList("thailand", "my")) {
                Map<String,Object> m = model("/country/" + code, lang);
                assertFalse(((List<?>)m.get("availableTypes")).contains("transit"));
                Map<?,?> intent = (Map<?,?>)m.get("countryIntent");
                assertEquals(false, intent.get("transit"));
                List<?> faqs = (List<?>)intent.get(lang.equals("en") ? "faqEn" : "faqZh");
                Map<?,?> transitFaq = faqs.stream().map(f -> (Map<?,?>)f)
                    .filter(f -> String.valueOf(f.get("q")).contains("240")).findFirst().orElseThrow();
                String answer = String.valueOf(transitFaq.get("a"));
                assertTrue(answer.startsWith(lang.equals("en") ? "No." : "不可以。"));
                JsonNode graph = mapper.readTree(String.valueOf(m.get("structuredData"))).get("@graph");
                Set<String> schemaPolicyUrls = new HashSet<>();
                for (JsonNode node : graph) if ("ItemList".equals(node.path("@type").asText())) {
                    for (JsonNode item : node.path("itemListElement")) {
                        schemaPolicyUrls.add(item.path("url").asText());
                    }
                }
                Set<String> expectedUrls = ((List<?>)m.get("availableTypes")).stream()
                    .map(type -> "https://chinavisamap.com/country/" + code + "/" + type + "?lang=" + lang)
                    .collect(Collectors.toSet());
                assertEquals(expectedUrls, schemaPolicyUrls, code + " schema must list only available policies");
            }
        }
        for (String lang : Arrays.asList("en", "zh")) {
            Map<String,Object> article = model("/articles/thailand-china-transit-2026", lang);
            assertEquals("auto", article.get("articleCheckerRoute"));
            assertFalse(String.valueOf(article.get("articleCheckerUrl")).contains("transit240"));
        }
    }

    @Test void verificationDateAndScopeFollowReviewedRulesRatherThanStaleExtras() throws Exception {
        assertEquals("2026-12-25", rules.version());
        for (String route : Arrays.asList("canada/unilateral", "thailand/mutual", "sg/mutual", "us/transit", "philippines/hainan")) {
            Map<String,Object> m = model("/country/" + route, "en");
            CountryPolicy policy = (CountryPolicy)m.get("policy");
            assertEquals("2026-12-25", policy.getLastVerified());
            JsonNode graph = mapper.readTree(String.valueOf(m.get("structuredData"))).get("@graph");
            assertEquals(metadata.pageLastModified("/country/" + route), graph.get(0).path("dateModified").asText());
            if (route.equals("thailand/mutual")) {
                assertTrue(policy.getOfficialSource().contains("11234802"));
                assertEquals(true, m.get("agreementTermsVerified"));
            }
            if (route.equals("sg/mutual")) assertEquals(false, m.get("agreementTermsVerified"));
        }
    }

    @Test void targetedPolicyPagesRenderTheVerifiedTermsAndConsistentMetadata() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            for (String route : Arrays.asList("au/unilateral", "gb/unilateral", "indonesia/transit")) {
                MvcResult result = mvc.perform(get("/country/" + route).param("lang", lang))
                        .andExpect(status().isOk()).andReturn();
                Map<String, Object> model = result.getModelAndView().getModel();
                Map<?, ?> intent = (Map<?, ?>) model.get("countryIntent");
                String localeSuffix = "zh".equals(lang) ? "Zh" : "En";
                String html = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
                JsonNode web = mapper.readTree(String.valueOf(model.get("structuredData"))).path("@graph").get(0);
                assertEquals(intent.get("seoTitle" + localeSuffix), web.path("name").asText());
                assertEquals(intent.get("seoDesc" + localeSuffix), web.path("description").asText());
                if (route.endsWith("/unilateral")) {
                    assertTrue(html.contains("<time datetime=\"2028-12-31\">"));
                    assertTrue(html.contains("entryMode=direct#stay-calculator"));
                } else {
                    String city = "zh".equals(lang) ? "雅加达" : "Jakarta";
                    String destination = "zh".equals(lang) ? "新加坡" : "Singapore";
                    assertTrue(html.contains(city + " →"));
                    assertTrue(html.contains("→ " + destination));
                    assertTrue(html.contains("https://www.nia.gov.cn/n741440/n741577/c1731205/content.html"));
                    assertTrue(html.contains("entryMode=transit240&amp;purpose=transit#eligibility-checker"));
                }
            }
        }
        assertEquals("", model("/country/brunei/unilateral", "zh").get("policyExpiryDate"));
    }

    @Test void ukArticleAnswersBeforeShowingTheDirectEntryTool() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            MvcResult result = mvc.perform(get("/articles/uk-china-direct-2026").param("lang", lang))
                    .andExpect(status().isOk()).andReturn();
            String html = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            int leadStart = html.indexOf("class=\"article-lead\"");
            int toolStart = html.indexOf("class=\"article-task\"");
            String publishedDeadline = "zh".equals(lang) ? "2028年12月31日24时" : "December 31, 2028";
            assertTrue(leadStart >= 0 && toolStart > leadStart);
            assertTrue(html.substring(leadStart, toolStart).contains(publishedDeadline));
            assertEquals("/country/gb?lang=" + lang + "&entryMode=direct#eligibility-checker",
                    result.getModelAndView().getModel().get("articleCheckerUrl"));
        }
    }

    @Test void searchLandingPagesRenderMatchingTitlesAndAnswers() throws Exception {
        Map<String, String> pages = new LinkedHashMap<>();
        pages.put("/country/pl", "Do Polish Citizens Need a Visa for China? | 30-Day Rules");
        pages.put("/country/italy/unilateral", "China 30-Day Visa-Free Entry for Italian Passport Holders");
        for (Map.Entry<String, String> page : pages.entrySet()) {
            MvcResult result = mvc.perform(get(page.getKey()).param("lang", "en"))
                    .andExpect(status().isOk()).andReturn();
            Map<String, Object> model = result.getModelAndView().getModel();
            String html = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            JsonNode schema = mapper.readTree(String.valueOf(model.get("structuredData"))).path("@graph").get(0);
            assertTrue(html.contains("<title>" + page.getValue() + "</title>"));
            assertEquals(page.getValue(), schema.path("name").asText());
            assertTrue(html.contains(page.getKey().endsWith("/pl") ? "Polish ordinary passport holders can visit China visa-free"
                    : "30-day visa-free entry for Italian passport holders"));
        }
    }

    @Test void countingExampleLinksToTheRenderedNationalityPicker() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            String html = mvc.perform(get("/articles/calculate-visafree-stay-days-china").param("lang", lang))
                    .andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            int lead = html.indexOf("class=\"article-lead\"");
            int tool = html.indexOf("id=\"article-trip-tool\"");
            assertTrue(lead >= 0 && tool > lead);
            assertTrue(html.contains("id=\"article-passport-country\""));
            assertTrue(html.contains("href=\"#article-trip-tool\" data-action=\"article_calculator_jump\""));
        }
    }

    private Map<String,Object> model(String path, String lang) throws Exception {
        return mvc.perform(get(path).param("lang", lang)).andExpect(status().isOk()).andReturn().getModelAndView().getModel();
    }
    private Set<String> codes(Object raw) {
        return ((List<Map<String,Object>>)raw).stream().map(m -> String.valueOf(m.get("code"))).collect(Collectors.toSet());
    }
}
