package com.chinavisamap;

import com.chinavisamap.service.CityGuideService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CityGuideIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired CityGuideService cities;
    @Autowired ObjectMapper mapper;

    private String page(String path) throws Exception {
        return mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test void bilingualCityPagesAreDiscoverableAndUnique() throws Exception {
        String sitemap = page("/sitemap.xml");
        Set<String> titles = new HashSet<>();
        assertEquals(16, cities.all().size());
        for (String lang : Arrays.asList("en", "zh")) {
            String hub = page("/cities?lang=" + lang);
            assertTrue(sitemap.contains("/cities?lang=" + lang));
            assertTrue(hub.contains("\"@type\":\"ItemList\""));
            assertTrue(hub.contains("data-interest=\"food\""));
            for (CityGuideService.City city : cities.all()) {
                String path = "/city/" + city.slug + "?lang=" + lang;
                String photos = "/cities/" + city.slug;
                assertTrue(hub.contains(photos + "-card.webp"));
                assertTrue(hub.contains("data-interests=\"" + city.interests + "\""));
                assertTrue(sitemap.contains("<loc>https://chinavisamap.com" + path + "</loc>"));
                assertTrue(hub.contains("href=\"" + path + "\""));
                MvcResult response = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
                String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);
                assertTrue(html.contains("rel=\"canonical\" href=\"https://chinavisamap.com" + path + "\""));
                assertTrue(html.contains("hreflang=\"zh\""));
                assertTrue(html.contains("hreflang=\"en\""));
                assertTrue(html.contains("hreflang=\"x-default\""));
                assertTrue(html.contains("content=\"index,follow\""));
                assertTrue(html.contains(city.stops.get(0).nameZh));
                assertTrue(html.contains("property=\"og:image\" content=\"https://chinavisamap.com" + photos + ".webp\""));
                assertTrue(html.contains("src=\"" + photos + "-local.webp\""));
                assertTrue(html.contains("alt=\"" + city.scene.alt(lang) + "\""));
                assertTrue(html.contains(city.cover.source) && html.contains(city.scene.source));
                assertTrue(html.contains("data-local=") && html.contains("id=\"trip-country\""));
                Set<String> sources = new HashSet<>(Arrays.asList(city.cover.source, city.scene.source));
                for (CityGuideService.Photo photo : city.gallery) {
                    assertTrue(html.contains(photo.source));
                    assertTrue(sources.add(photo.source), city.slug + " repeats a photo");
                }
                assertTrue(html.contains("data-place=\"" + city.phrase + "\""));
                assertTrue(html.contains(city.phraseEn));
                assertEquals(3, city.waypoints.size());
                for (CityGuideService.Place waypoint : city.waypoints) {
                    assertTrue(html.contains("data-place=\"" + waypoint.nameZh + "\""));
                    assertTrue(hub.contains(waypoint.nameZh));
                }
                for (String key : Arrays.asList("experienceTitle", "dish", "stay", "visitorQuestion")) {
                    assertTrue(html.contains(city.copy(lang).get(key)), city.slug + " " + key);
                }
                for (CityGuideService.Stop stop : city.stops) {
                    assertTrue(html.contains("en".equals(lang) ? stop.planEn : stop.planZh));
                }
                JsonNode graph = mapper.readTree((String)response.getModelAndView().getModel().get("structuredData"));
                assertEquals(city.cover.alt(lang), graph.at("/@graph/0/primaryImageOfPage/caption").asText());
                assertEquals(4, graph.at("/@graph/0/image").size());
                assertEquals(city.scene.source, graph.at("/@graph/0/image/1/isBasedOn").asText());
                assertTrue(titles.add(graph.at("/@graph/0/name").asText()));
                assertEquals(3, graph.at("/@graph/0/mainEntity/includesAttraction").size());
                assertEquals(1, graph.at("/@graph/0/breadcrumb/itemListElement/0/position").asInt());
            }
        }
        assertFalse(sitemap.contains("country="));
        mvc.perform(get("/city/not-a-city")).andExpect(status().isNotFound());
    }

    @Test void aPassportFiltersTheCurrentOptionsWithoutCreatingIndexableVariants() throws Exception {
        String us = page("/city/shanghai?lang=en&country=us");
        assertTrue(us.contains("<strong>United States</strong>"));
        assertTrue(us.contains("noindex,follow"));
        assertTrue(us.contains("entryMode=transit240"));
        assertFalse(us.contains("entryMode=direct"));
        assertFalse(us.contains("entryMode=hainan"));
        assertTrue(us.contains("/city/shanghai?lang=zh&amp;country=us#entry"));
        String laos = page("/city/sanya?country=la");
        assertTrue(laos.contains("entryMode=hainan"));
        assertFalse(laos.contains("entryMode=transit240"));
        assertFalse(page("/city/guangzhou?country=laos").contains("entryMode=hainan"));
        assertTrue(page("/city/beijing?country=sg").contains("entryMode=direct"));
        assertTrue(page("/city/chengdu?country=france").contains("2028-12-31"));
        assertTrue(page("/city/shenzhen?country=other").contains("/transit-check?lang=en"));
        mvc.perform(get("/city/sanya?country=invalid")).andExpect(status().isBadRequest());
    }

    @Test void localPortsAreDistinctFromThePermittedTravelArea() {
        assertEquals(3, cities.cityPorts(cities.find("guangzhou"), "zh").size());
        assertEquals(2, cities.cityPorts(cities.find("shenzhen"), "en").size());
        assertEquals(1, cities.cityPorts(cities.find("sanya"), "en").size());
        assertEquals(2, cities.cityPorts(cities.find("chengdu"), "zh").size());
        assertTrue(cities.area(cities.find("chengdu"), "en").contains("Leshan"));
        assertFalse(cities.area(cities.find("chengdu"), "zh").contains("阿坝"));
    }
}
