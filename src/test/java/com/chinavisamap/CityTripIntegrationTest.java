package com.chinavisamap;

import com.chinavisamap.service.CityGuideService;
import com.chinavisamap.service.CityTripService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CityTripIntegrationTest {
    private static final Pattern PASSPORT_LINK = Pattern.compile("href=\"[^\"]*[?&](?:amp;)?country=");
    @Autowired MockMvc mvc;
    @Autowired CityGuideService cities;
    @Autowired CityTripService trips;
    @Autowired ObjectMapper mapper;

    private String page(String url) throws Exception {
        return mvc.perform(get(url)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test void planningIsDiscoverableInBothLanguagesWithoutSavingAnythingOnTheServer() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            String home = page("/?lang=" + lang);
            assertTrue(home.contains("/cities?lang=" + lang + "#city-search-heading"));
            assertTrue(home.contains("id=\"resume-plan\" hidden"));
            assertTrue(home.contains("data-length=\"10\""));
            String article = page("/articles/calculate-visafree-stay-days-china?lang=" + lang);
            assertTrue(article.contains("id=\"my-trip-title\""));
            assertTrue(article.contains("#home-itineraries"));
            assertTrue(article.contains("/articles/china-visafree-multiple-entry-rules?lang=" + lang));
            assertFalse(article.contains("/articles/china-cultural-event-participation-visafree-rules"));
            for (CityGuideService.City city : cities.all()) {
                String html = page("/city/" + city.slug + "?lang=" + lang);
                for (String choice : Arrays.asList("6h","12h","1d","3d","5d")) {
                    assertTrue(html.contains("data-duration=\"" + choice + "\""),city.slug);
                }
                assertTrue(html.contains("class=\"time-budget\""));
                assertTrue(html.contains("data-save=\"city\""));
                assertTrue(html.contains("data-save=\"place\""));
                assertTrue(html.contains("id=\"city-trip-panel\""));
                assertFalse(html.contains("id=\"city-trip-panel\" open"));
                assertTrue(city.copy(lang).get("dayFive").length() > 8);
            }
        }
        assertTrue(page("/country/france?lang=en").contains("Can French passport holders enter China without a visa?"));
    }

    @Test void bilingualItinerariesAreLinkedAndHaveCleanSearchMetadata() throws Exception {
        String sitemap = page("/sitemap.xml");
        assertEquals(6, cities.routes().size());
        for (String lang : Arrays.asList("en", "zh")) {
            String hub = page("/cities?lang=" + lang);
            assertTrue(hub.contains("id=\"visa-map\""));
            assertFalse(PASSPORT_LINK.matcher(hub).find());
            for (CityGuideService.Route route : cities.routes()) {
                String path = "/routes/" + route.slug + "?lang=" + lang;
                String url = "https://chinavisamap.com" + path;
                assertTrue(sitemap.contains("<loc>" + url + "</loc>"));
                assertTrue(hub.contains("href=\"" + path + "\""));
                MvcResult response = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
                String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);
                assertTrue(html.contains("rel=\"canonical\" href=\"" + url + "\""));
                assertTrue(html.contains("hreflang=\"x-default\""));
                assertTrue(html.contains("id=\"multi-trip\""));
                assertFalse(PASSPORT_LINK.matcher(html).find());
                JsonNode trip = mapper.readTree((String)response.getModelAndView()
                        .getModel().get("structuredData")).at("/@graph/0/mainEntity");
                assertEquals("TouristTrip", trip.path("@type").asText());
                assertEquals(route.title(lang), trip.path("name").asText());
                for (int i=0; i<route.stops.size(); i++) {
                    String city = "/city/" + route.stops.get(i) + "?lang=" + lang;
                    assertTrue(html.contains("href=\"" + city + "\""));
                    assertTrue(trip.at("/itinerary/itemListElement/" + i + "/item").asText().endsWith(city));
                }
            }
        }
        String custom = page("/routes/chengdu-chongqing?lang=en&country=us");
        assertTrue(custom.contains("noindex,follow"));
        assertTrue(custom.contains("lang=zh&amp;country=us#city-trip"));
        assertTrue(custom.contains("/city/chengdu?lang=en&amp;country=us"));
        mvc.perform(get("/routes/invalid")).andExpect(status().isNotFound());
        mvc.perform(get("/cities?country=invalid")).andExpect(status().isBadRequest());
    }

    @Test void policyArticlesLinkToMatchingTrips() throws Exception {
        assertTrue(page("/articles/multi-city-travel-240-hour-china-transit?lang=en")
                .contains("/routes/shanghai-suzhou-hangzhou?lang=en"));
        assertTrue(page("/articles/asean-guilin-six-day-group-visa-free?lang=zh")
                .contains("/city/guilin?lang=zh"));
        assertTrue(page("/articles/hainan-visa-free-30-days-guangzhou-transfer?lang=en")
                .contains("/routes/haikou-sanya?lang=en"));
    }

    @Test void portDirectoryRendersEveryEntryAndSeparatesCityGuides() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            String ports = page("/transit-ports?lang=" + lang);
            String body = ports.split("<tbody id=\"regions\">")[1].split("</tbody>")[0];
            assertEquals(65, body.split("<li>").length - 1);
            assertFalse(body.contains("<li></li>"));
            assertEquals(47, body.split(" · ").length - 1);
            assertTrue(body.contains("NKG · ") && body.contains("WUX · ") && body.contains("LJG · "));
            assertTrue(body.contains("/city/suzhou?lang=" + lang + "#entry"));
            assertTrue(ports.contains("id=\"port-filter\""));
            assertTrue(ports.contains(lang.equals("en") ? "Permitted stay areas" : "允许停留活动区域"));
        }
    }

    @Test void searchAndLandingPagesOfferUsableNextSteps() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            String search = page("/?keyword=India&lang=" + lang);
            assertFalse(search.contains("class=\"home-route-tabs\""));
            assertTrue(search.contains("/?lang=" + lang + "#transit"));
            assertTrue(search.contains("/transit-check?lang=" + lang));
            String home = page("/?lang=" + lang);
            assertTrue(home.contains("id=\"passport-country\""));
            assertTrue(home.contains("id=\"comparison\""));
            assertTrue(page("/country/philippines?lang=" + lang).contains("id=\"regional-entry\""));
            assertTrue(page("/transit-check?lang=" + lang).contains("id=\"short-connection\""));
        }
    }

    @Test void homeLinksTheLiveToolsAndBilingualTravelGuidesInReadingOrder() throws Exception {
        for (String lang : Arrays.asList("en", "zh")) {
            String home = page("/?lang=" + lang);
            assertTrue(home.contains("action=\"/entry-options\""));
            assertTrue(home.contains("data-action=\"country_selected\""));
            assertTrue(home.contains("src=\"/brand.svg\""));
            assertTrue(home.contains("srcset=\"/cities/zhangjiajie-card.webp\""));
            assertTrue(home.contains(lang.equals("en") ? "Pandas &amp; teahouses" : "大熊猫与茶馆"));
            int last = -1;
            for (String key : Arrays.asList("passport-country", "resume-plan", "city-feature-title", "home-itineraries",
                    "travel-tips", "featured-countries-title", "policy-news", "comparison", "questions", "verification-title")) {
                int position = home.indexOf("id=\"" + key + "\"");
                assertTrue(position > last, key);
                last = position;
            }
            for (String id : Arrays.asList("unilateral", "mutual", "transit", "hainan", "group-visa-free")) {
                assertTrue(home.contains("href=\"#" + id + "\""));
                assertTrue(home.contains("id=\"" + id + "\" class=\"policy-list\""));
            }
            for (CityGuideService.Route route : cities.routes()) {
                assertTrue(home.contains("href=\"/routes/" + route.slug + "?lang=" + lang + "\""));
            }
            for (String slug : Arrays.asList("shanghai", "beijing", "chengdu", "suzhou", "chongqing", "hangzhou")) {
                assertTrue(home.contains("href=\"/city/" + slug + "?lang=" + lang + "\""));
            }
            for (String href : Arrays.asList("/cities?lang=" + lang + "#visa-map", "/cities?lang=" + lang + "#routes",
                    "/transit-ports?lang=" + lang, "/articles/calculate-visafree-stay-days-china?lang=" + lang + "#article-trip-tool")) {
                assertTrue(home.contains("href=\"" + href + "\""), href);
            }
            String search = page("/?keyword=France&lang=" + lang);
            assertFalse(search.contains("class=\"trip-start\""));
            assertTrue(search.contains("href=\"/country/france?lang=" + lang + "\""));
            assertTrue(search.contains("content=\"noindex,follow\""));
        }
    }

    @Test void sharedNavigationAndHomepageAssetsAreServed() throws Exception {
        for (String path : Arrays.asList("/css/site.css", "/css/home.css", "/js/home.js", "/js/navigation.js", "/brand.svg")) {
            mvc.perform(get(path)).andExpect(status().isOk());
        }
    }

    @Test void mapSeparatesCityEligibilityFromPorts() throws Exception {
        assertTrue(cities.cityPorts(cities.find("suzhou"), "en").isEmpty());
        assertTrue(cities.area(cities.find("suzhou"), "zh").contains("江苏"));
        assertTrue(page("/city/suzhou?lang=en").contains("No designated port in Suzhou"));
        assertEquals("transit", trips.markers("us").get("suzhou"));
        assertEquals("general", trips.markers("sg").get("harbin"));
        assertEquals("regional", trips.markers("philippines").get("haikou"));
        assertEquals("regional", trips.markers("myanmar").get("guilin"));
        assertEquals("review", trips.markers("myanmar").get("beijing"));
        assertTrue(page("/cities?country=us").contains("noindex,follow"));
        assertTrue(page("/cities?country=us").contains("lang=zh&amp;country=us#visa-map"));
    }

    private Map<String,Object> request(String code, String... stops) {
        Map<String,Object> input = new HashMap<>();
        input.put("country", code);
        input.put("origin", "JP");
        input.put("destination", "KR");
        input.put("cities", Arrays.asList(stops));
        input.put("entryDate", "2027-01-20");
        input.put("days", 7);
        input.put("onward", true);
        input.put("passportValid", true);
        return input;
    }

    private JsonNode result(Map<String,Object> input) {
        return mapper.valueToTree(trips.compare(input));
    }

    @Test void transitRequiresAllConfirmationsAndBothPorts() throws Exception {
        Map<String,Object> input = request("us", "shanghai", "suzhou", "hangzhou");
        assertEquals("pending", result(input).path("transitStatus").asText());
        input.put("entryPort", "上海浦东国际机场口岸");
        input.put("exitPort", "杭州萧山国际机场口岸");
        input.put("days", 10);
        MvcResult reply = mvc.perform(post("/api/city-trip").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(input)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store")).andReturn();
        JsonNode data = mapper.readTree(reply.getResponse().getContentAsByteArray());
        assertEquals("basic", data.path("transitStatus").asText());
        assertEquals("2027-01-30", data.path("transitEnd").asText());
        assertEquals("no_direct_rule", data.at("/direct/reason").asText());
        for (String field : Arrays.asList("onward", "passportValid")) {
            input.put(field, false);
            assertEquals("pending", result(input).path("transitStatus").asText());
            input.put(field, true);
        }
        input.put("destination", "JP");
        assertEquals("review", result(input).path("transitStatus").asText());
        input.put("destination", "HK");
        assertEquals("basic", result(input).path("transitStatus").asText());
        input.put("days", 11);
        assertFalse(result(input).path("duration").asBoolean());
        input.put("days", 7);
        input.put("exitPort", "guangdong-other");
        assertEquals("pending", result(input).path("transitStatus").asText());
        input.put("exitPort", "unlisted");
        assertEquals("review", result(input).path("transitStatus").asText());
    }

    @Test void sideTripsCannotExtendThePermittedArea() {
        for (String side : Arrays.asList("snow-town", "jiuzhaigou", "shangri-la")) {
            JsonNode data = result(request("us", "harbin", "chengdu", "kunming", side));
            assertEquals(side, data.at("/outside/0").asText());
            assertEquals("review", data.path("transitStatus").asText());
        }
        assertEquals(0, result(request("us", "leshan", "dali", "lijiang", "yangshuo")).path("outside").size());
    }

    @Test void regionalAndGroupConditionsDoNotCoverExtraStops() {
        Map<String,Object> input = request("ph", "haikou", "sanya");
        assertEquals("hainan_scope_required", result(input).at("/hainan/reason").asText());
        input.put("hainanOnly", true);
        assertEquals("hainan_conditions", result(input).at("/hainan/reason").asText());
        input.put("entryPort", "广州白云国际机场口岸");
        assertEquals("hainan_scope_required", result(input).at("/hainan/reason").asText());
        input.put("cities", Arrays.asList("haikou", "beijing"));
        assertFalse(result(input).path("island").asBoolean());
        input = request("cambodia", "guilin", "yangshuo");
        assertFalse(result(input).has("guilinGroup"));
        input.put("days", 6);
        assertTrue(result(input).path("guilinGroup").asBoolean());
        input.put("entryDate", "2020-01-01");
        assertFalse(result(input).has("guilinGroup"));
        input.put("entryDate", "2027-02-01");
        input.put("cities", Arrays.asList("guilin", "sanya"));
        assertFalse(result(input).has("guilinGroup"));
    }

    @Test void generalWaiversUseTheExistingRuleDatesAndAgreementChecks() {
        assertEquals("agreement_verification", result(request("sg","changsha")).at("/direct/reason").asText());
        assertEquals(90, result(request("thailand","haikou")).at("/direct/cumulativeDays").asInt());
        Map<String,Object> input = request("france","suzhou");
        assertEquals("eligible", result(input).at("/direct/status").asText());
        input.put("entryDate","2029-01-01");
        assertNotEquals("eligible", result(input).at("/direct/status").asText());
        input.put("entryDate","1999-01-01");
        assertFalse(result(input).path("available").asBoolean());
    }

    @Test void invalidChoicesCannotGenerateAnItinerary() {
        for (Map<String,Object> input : Arrays.asList(request("invalid","harbin"), request("us"),
                request("us","suzhou","suzhou"), request("us","unknown"))) {
            assertEquals("invalid", result(input).path("status").asText());
        }
        Map<String,Object> input = request("us","sanya");
        input.put("origin","CN");
        assertEquals("invalid", result(input).path("status").asText());
        input.put("origin","JP");
        input.put("entryDate","2027-02-29");
        assertEquals("invalid", result(input).path("status").asText());
    }
}
