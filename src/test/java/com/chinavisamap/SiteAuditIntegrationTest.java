package com.chinavisamap;

import com.chinavisamap.service.SiteMetadataService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class SiteAuditIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired SiteMetadataService metadata;

    @Test void articleCategoryAliasesReturnTheSameCompleteSetInBothLanguages() throws Exception {
        Set<String> expected = articleIds("en", "china-life-apps");
        assertEquals(8, expected.size());
        assertTrue(expected.contains("china-tourist-vat-tax-refund-guide-foreign-visitor"));
        assertTrue(expected.contains("china-visa-free-phone-sim-registration-rules-foreigners"));
        for (String lang : Arrays.asList("en", "zh")) {
            for (String category : Arrays.asList("china-life-apps", "China Life & Apps", "中国生活与APP", "中国生活与 APP")) {
                assertEquals(expected, articleIds(lang, category), lang + " / " + category);
                Map<String,Object> model = mvc.perform(get("/articles").param("lang", lang).param("category", category))
                        .andExpect(status().isOk()).andReturn().getModelAndView().getModel();
                assertEquals("china-life-apps", model.get("category"));
                assertEquals(lang.equals("zh") ? "中国生活与APP" : "China Life & Apps", model.get("categoryLabel"));
            }
            for (Map<String,String> category : com.chinavisamap.controller.ArticleController.ALL_CATEGORIES) {
                Set<String> ids = articleIds(lang, category.get("id"));
                assertFalse(ids.isEmpty());
                assertEquals(ids, articleIds(lang, category.get("en")));
                assertEquals(ids, articleIds(lang, category.get("zh")));
            }
            mvc.perform(get("/articles").param("lang", lang).param("category", "china-life-apps"))
                    .andExpect(model().attribute("noIndex", true))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("category=china-life-apps")));
        }
        assertTrue(articleIds("en", "unknown-category").isEmpty());
    }

    @SuppressWarnings("unchecked")
    private Set<String> articleIds(String lang, String category) throws Exception {
        List<Map<String,Object>> articles = (List<Map<String,Object>>) mvc.perform(get("/articles")
                .param("lang", lang).param("category", category).param("size", "50"))
                .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("articlePageList");
        return articles.stream().map(a -> String.valueOf(a.get("id"))).collect(Collectors.toSet());
    }

    @Test void publicShareCardsUseTheCanonicalUrlAndExcludePersonalizedInputs() throws Exception {
        for (String path : Arrays.asList("/", "/cities", "/city/shanghai", "/routes/chengdu-chongqing",
                "/articles", "/articles/calculate-visafree-stay-days-china", "/country/us",
                "/country/indonesia/transit", "/transit-check", "/transit-ports", "/about", "/visa-guide",
                "/ja/china-visa/japan", "/ko/china-visa/korea", "/th/china-visa/thailand")) {
            boolean localized = path.contains("/china-visa/");
            String html = mvc.perform(get(path).param("lang", "zh").param("country", "us")
                    .param("keyword", "private-search").param("entryDate", "2027-03-11"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            String expected = "https://chinavisamap.com" + path + (localized ? "" : "?lang=zh");
            String head = html.substring(0, html.indexOf("</head>"));
            assertTrue(head.contains("property=\"og:url\" content=\"" + expected + "\""), path);
            assertTrue(head.contains("name=\"twitter:card\" content=\"summary_large_image\""), path);
            assertTrue(head.contains("name=\"twitter:image\" content=\"https://chinavisamap.com/"), path);
            assertTrue(head.contains("property=\"og:description\" content=\""), path);
            assertEquals(1, head.split("property=\"og:title\"", -1).length - 1, path);
            assertFalse(head.contains("private-search") || head.contains("2027-03-11"), path);
            assertEquals(1, html.split("id=\"share-sheet\"", -1).length - 1, path);
            assertTrue(html.contains("aria-controls=\"share-sheet\""), path);
            for (String network : Arrays.asList("facebook", "x", "telegram", "whatsapp"))
                assertTrue(html.contains("data-network=\"" + network + "\""), path);
        }
    }

    @Test void bilingualShareActionsArePlacedBesideTheContentTheyShare() throws Exception {
        for (String lang : Arrays.asList("en","zh")) {
            for (String path : Arrays.asList("/city/shanghai","/routes/chengdu-chongqing",
                    "/articles/hainan-visa-free-30-days-guangzhou-transfer","/country/indonesia/transit")) {
                String html = mvc.perform(get(path).param("lang",lang)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                String source = path.startsWith("/city/") ? "city_title" : path.startsWith("/routes/") ? "route_title" :
                        path.startsWith("/articles/") ? "article_end" : "policy_summary";
                assertTrue(html.contains("data-share-source=\"" + source + "\""),path);
                assertEquals(!path.startsWith("/country/"), html.contains("data-share-source=\"mobile_bar\""),path);
                assertEquals(1,html.split("id=\"share-sheet\"",-1).length-1);
                if (source.equals("article_end")) {
                    int position=html.indexOf("class=\"article-share\"");
                    assertTrue(position>html.indexOf("class=\"article-content\""));
                    assertTrue(position<html.indexOf("class=\"related-article-list\""));
                    assertTrue(html.contains("data-save=\"article\""));
                }
            }
        }
    }

    @Test void shareAssetsArePublic() throws Exception {
        for (String asset : Arrays.asList("/js/share.js", "/css/share.css", "/share-cover.jpg"))
            mvc.perform(get(asset)).andExpect(status().isOk());
    }

    @Test void normalizedLanguageSurvivesPresentationOverrides() throws Exception {
        for (String path : new String[]{"/country/thailand", "/country/my", "/country/korea", "/articles/thailand-china-transit-2026"}) {
            Map<String,Object> lower = mvc.perform(get(path).param("lang", "zh")).andExpect(status().isOk()).andReturn().getModelAndView().getModel();
            Map<String,Object> upper = mvc.perform(get(path).param("lang", "ZH")).andExpect(status().isOk()).andReturn().getModelAndView().getModel();
            for (String field : new String[]{"lang", "structuredData", "canonicalUrl", "articleCheckerUrl", "countryIntent"})
                assertEquals(lower.get(field), upper.get(field), path + " language mismatch: " + field);
        }
    }

    @Test void sitemapUsesPageModificationDatesSeparatelyFromPolicyVerification() throws Exception {
        byte[] bytes = mvc.perform(get("/sitemap.xml")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        org.w3c.dom.NodeList urls = factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes)).getElementsByTagName("url");
        java.util.Map<String,String> dates = new java.util.HashMap<>();
        for (int i = 0; i < urls.getLength(); i++) {
            org.w3c.dom.Element url = (org.w3c.dom.Element)urls.item(i);
            dates.put(url.getElementsByTagName("loc").item(0).getTextContent(), url.getElementsByTagName("lastmod").item(0).getTextContent());
        }
        for (String lang : new String[]{"en", "zh"}) {
            assertEquals("2027-01-01", dates.get("https://chinavisamap.com/?lang=" + lang));
            assertEquals("2027-01-01", dates.get("https://chinavisamap.com/transit-check?lang=" + lang));
            assertEquals("2027-01-01", dates.get("https://chinavisamap.com/transit-ports?lang=" + lang));
            assertEquals("2027-01-01", dates.get("https://chinavisamap.com/about?lang=" + lang));
            assertEquals("2027-01-01", dates.get("https://chinavisamap.com/visa-guide?lang=" + lang));
            assertEquals("2027-01-01", dates.get("https://chinavisamap.com/country/canada?lang=" + lang));
            assertEquals("2027-01-01", dates.get("https://chinavisamap.com/articles/china-visa-free-policy-2027?lang=" + lang));
            assertEquals("2027-01-01", dates.get("https://chinavisamap.com/articles/hainan-visa-free-30-days-guangzhou-transfer?lang=" + lang));
            assertEquals("2026-12-25", dates.get("https://chinavisamap.com/country/pl?lang=" + lang));
            assertEquals("2026-12-25", dates.get("https://chinavisamap.com/country/italy/unilateral?lang=" + lang));
            assertEquals("2026-12-26", dates.get("https://chinavisamap.com/articles/calculate-visafree-stay-days-china?lang=" + lang));
            assertEquals("2026-12-25", dates.get("https://chinavisamap.com/country/au?lang=" + lang));
            assertEquals("2026-12-25", dates.get("https://chinavisamap.com/country/au/unilateral?lang=" + lang));
            assertEquals("2026-12-25", dates.get("https://chinavisamap.com/country/thailand?lang=" + lang));
            assertEquals("2026-12-25", dates.get("https://chinavisamap.com/country/us/transit?lang=" + lang));
        }
        for (java.util.Map.Entry<String,String> entry : dates.entrySet()) {
            if (entry.getKey().contains("/country/")) {
                assertNotEquals("2026-11-01", entry.getValue(), "Country page is using the sitemap fallback date: " + entry.getKey());
            }
        }
        assertEquals("2027-01-01", metadata.lastVerified());
    }

    @Test void regionalGuidesAndTransitPortTableAreReachableInBothLanguages() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            String home = mvc.perform(get("/").param("lang", lang)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertTrue(home.contains("/articles/asean-guilin-six-day-group-visa-free?lang=" + lang));
            assertTrue(home.contains("/transit-ports?lang=" + lang));

            String transit = mvc.perform(get("/transit-check").param("lang", lang)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertTrue(transit.contains("id=\"transit-ports\""));
            assertTrue(transit.contains("/transit-ports?lang=" + lang));
            assertFalse(transit.contains("scope=\"row\""));

            String ports = mvc.perform(get("/transit-ports").param("lang", lang)).andExpect(status().isOk())
                    .andExpect(model().attribute("canonicalUrl", "https://chinavisamap.com/transit-ports?lang=" + lang))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertTrue(ports.contains("hreflang=\"en\" href=\"https://chinavisamap.com/transit-ports?lang=en\""));
            assertTrue(ports.contains("hreflang=\"zh\" href=\"https://chinavisamap.com/transit-ports?lang=zh\""));
            assertTrue(ports.contains(lang.equals("zh") ? "65个适用口岸" : "65 Eligible Ports"));
            assertEquals(24, ports.split("scope=\"row\"", -1).length - 1);
            assertTrue(ports.contains(lang.equals("zh") ? "中山港口岸中山港区客运码头" : "Zhongshan Passenger Terminal"));

            mvc.perform(get("/country/us/transit").param("lang", lang)).andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("/transit-ports?lang=" + lang)));
        }
    }

    @Test void malformedRequiredJsonFailsInsteadOfRenderingAnEmptySite() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = org.mockito.Mockito.mock(com.fasterxml.jackson.databind.ObjectMapper.class);
        org.mockito.Mockito.when(mapper.readValue(org.mockito.ArgumentMatchers.any(java.io.InputStream.class),
                org.mockito.ArgumentMatchers.<com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>>any()))
                .thenThrow(new IllegalArgumentException("bad data"));
        assertThrows(IllegalStateException.class, () -> new com.chinavisamap.controller.IndexController(null, null, null, null, mapper));
    }

    @Test void publicSiteDoesNotExposeMetricsOrCredentialedWildcardCors() throws Exception {
        mvc.perform(get("/actuator/metrics")).andExpect(status().isNotFound());
        mvc.perform(options("/api/eligibility/au").header("Origin", "https://chinavisamap.com")
                .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "Content-Type"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "https://chinavisamap.com"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
        mvc.perform(options("/api/eligibility/au").header("Origin", "https://example.net")
                .header("Access-Control-Request-Method", "POST")).andExpect(status().isForbidden());
    }

    @Test void everyArticleCarriesItsUpdateAndSourceRecordInBothLanguages() throws Exception {
        for (Map<String, Object> article : loadJson("articles.json")) {
            String id = String.valueOf(article.get("id"));
            assertTrue(String.valueOf(article.get("dateModified")).matches("\\d{4}-\\d{2}-\\d{2}"), id);
            assertFalse(String.valueOf(article.get("sourceNoteEn")).isBlank(), id);
            assertFalse(String.valueOf(article.get("sourceNoteZh")).isBlank(), id);
            List<?> sources = (List<?>) article.get("officialSources");
            assertFalse(sources == null || sources.isEmpty(), id);
            for (Object source : sources) assertTrue(String.valueOf(source).startsWith("https://"), id);
        }
        Map<String, Map<String, Object>> articles = articlesById();
        assertTrue(String.valueOf(articles.get("china-visafree-medical-treatment-stay-rule").get("sourceNoteZh")).contains("12月25日"));
        assertTrue(String.valueOf(articles.get("japan-china-direct-eligibility-2026").get("sourceNoteEn")).contains("December 25, 2026"));
        assertTrue(String.valueOf(articles.get("hong-kong-macao-hainan-six-day-tour-group").get("sourceNoteZh")).contains("12月25日"));
    }

    @Test void featuredCityLinksAreReciprocalAndCoverEveryCityOnce() throws Exception {
        List<Map<String, Object>> routes = loadJson("city-routes.json");
        Map<String, List<String>> routeArticles = new LinkedHashMap<>();
        for (Map<String, Object> route : routes) routeArticles.put(String.valueOf(route.get("slug")), stringList(route.get("articles")));
        Map<String, Integer> cityCount = new HashMap<>();
        Map<String, List<String>> cityFeatures = new LinkedHashMap<>();
        Map<String, Integer> routeCount = new HashMap<>();
        Map<String, String> routeFeatures = new LinkedHashMap<>();
        for (Map<String, Object> article : loadJson("articles.json")) {
            String id = String.valueOf(article.get("id"));
            Set<String> cities = new HashSet<>(stringList(article.get("citySlugs")));
            for (String city : stringList(article.get("featuredCities"))) {
                assertTrue(cities.contains(city), "City feature is not reciprocal: " + id + " -> " + city);
                cityCount.merge(city, 1, Integer::sum);
                cityFeatures.computeIfAbsent(city, ignored -> new ArrayList<>()).add(id);
            }
            String route = String.valueOf(article.getOrDefault("featuredRoute", ""));
            if (!route.isEmpty()) {
                assertTrue(routeArticles.getOrDefault(route, List.of()).contains(id), "Route feature is not reciprocal: " + id + " -> " + route);
                routeCount.merge(route, 1, Integer::sum);
                routeFeatures.put(route, id);
            }
        }
        assertEquals(loadJson("cities.json").size(), cityCount.size());
        assertEquals(16, cityCount.size());
        assertTrue(cityCount.values().stream().allMatch(count -> count == 1));
        assertTrue(routeCount.values().stream().allMatch(count -> count == 1));
        assertTrue(cityCount.containsKey("haikou") && cityCount.containsKey("sanya"));
        assertTrue(routeArticles.get("haikou-sanya").contains("hainan-visa-free-30-days-guangzhou-transfer"));
        assertFalse(routeArticles.get("haikou-sanya").contains("airport-security-check-china-for-overseas-passenger"));
        for (Map.Entry<String, List<String>> entry : cityFeatures.entrySet()) {
            String html = mvc.perform(get("/city/" + entry.getKey()).param("lang", "en"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            for (String id : entry.getValue()) assertTrue(html.contains("data-guide=\"" + id + "\""), entry.getKey() + " is missing featured guide " + id);
        }
        for (Map.Entry<String, String> entry : routeFeatures.entrySet()) {
            String html = mvc.perform(get("/routes/" + entry.getKey()).param("lang", "en"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertTrue(html.contains("data-guide=\"" + entry.getValue() + "\""), entry.getKey() + " is missing featured guide " + entry.getValue());
        }
        String hainanRoute = mvc.perform(get("/routes/haikou-sanya").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(hainanRoute.contains("/articles/airport-security-check-china-for-overseas-passenger"));
    }

    @Test void datesReadNaturallyAndSourceNotesAreVisibleToReaders() throws Exception {
        String en = mvc.perform(get("/articles/china-tourist-vat-tax-refund-guide-foreign-visitor").param("lang", "en"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(en.contains("Updated Nov 7, 2026"));
        assertTrue(en.contains("datetime=\"2026-11-07\""));
        assertTrue(en.contains("Editorial note:"));
        assertTrue(en.contains("Checked on 7 November 2026 against the revised 2025 rules"));
        String zh = mvc.perform(get("/articles/china-tourist-vat-tax-refund-guide-foreign-visitor").param("lang", "zh"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(zh.contains("更新于 2026年11月7日"));
        assertTrue(zh.contains("编辑说明："));
        assertTrue(zh.contains("2026年11月7日对照2025年修订办法"));
        String hub = mvc.perform(get("/articles").param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(hub.contains("Updated Dec 26, 2026"));
        assertFalse(hub.contains("Updated 2026-12-26"));
        String city = mvc.perform(get("/city/shanghai").param("lang", "en")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(city.contains("Updated Dec 26, 2026"));
    }

    @Test void paginationLinksOmitEmptyFiltersAndKeepActiveOnes() throws Exception {
        String html = mvc.perform(get("/articles").param("lang", "en").param("page", "2"))
                .andExpect(status().isOk()).andExpect(model().attribute("noIndex", false))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(html.contains("href=\"/articles?lang=en#guides\""));
        assertTrue(html.contains("href=\"/articles?lang=en&amp;page=3#guides\""));
        assertFalse(html.contains("keyword=&amp;category="));
        Map<String, Object> filtered = mvc.perform(get("/articles").param("lang", "en")
                        .param("category", "country-visa-guides").param("page", "2"))
                .andExpect(status().isOk()).andReturn().getModelAndView().getModel();
        assertEquals("/articles?lang=en&category=country-visa-guides#guides", filtered.get("prevPageUrl"));
        assertEquals("/articles?lang=en&category=country-visa-guides&page=3#guides", filtered.get("nextPageUrl"));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> loadJson(String name) throws Exception {
        return new ObjectMapper().readValue(new ClassPathResource(name).getInputStream(), List.class);
    }

    private Map<String, Map<String, Object>> articlesById() throws Exception {
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Map<String, Object> article : loadJson("articles.json")) byId.put(String.valueOf(article.get("id")), article);
        return byId;
    }

    private List<String> stringList(Object value) {
        List<String> result = new ArrayList<>();
        if (value instanceof List) for (Object item : (List<?>) value) result.add(String.valueOf(item));
        return result;
    }
}
