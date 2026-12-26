package com.chinavisamap;

import com.chinavisamap.service.CityGuideService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class TravelPlannerIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired CityGuideService cities;

    private Map<String,Object> data(Object... pairs) {
        Map<String,Object> data = new LinkedHashMap<>();
        for(int i=0; i<pairs.length; i+=2) data.put((String)pairs[i],pairs[i+1]);
        return data;
    }

    private JsonNode call(String path, Map<String, Object> payload) throws Exception {
        return mapper.readTree(mvc.perform(post("/api/eligibility/" + path)
                .contentType("application/json").content(mapper.writeValueAsBytes(payload)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray());
    }

    @Test void wwwRedirectPreservesRawPathAndQueryAndCannotReflectOtherHosts() throws Exception {
        String path = "/city/shanghai?lang=zh&country=us&utm_source=a%2Bb%20c";
        mvc.perform(get(URI.create("https://www.chinavisamap.com" + path)))
                .andExpect(status().is(308)).andExpect(header().string("Location", "https://chinavisamap.com" + path));
        mvc.perform(post("https://www.chinavisamap.com/api/eligibility/us"))
                .andExpect(status().is(308)).andExpect(header().string("Location","https://chinavisamap.com/api/eligibility/us"));
        for (String host : Arrays.asList("chinavisamap.com","127.0.0.1","www.chinavisamap.com.example.org")) {
            mvc.perform(get("https://" + host + "/city/shanghai")).andExpect(status().isOk());
        }
    }

    @Test void datesRespectMidnightEntryCutoffAndRoute() throws Exception {
        Map<String,Object> trip = new HashMap<>(data("mode","direct","entryDate","2026-12-20","departureDate","2027-01-20"));
        JsonNode direct = call("de/stay-plan",trip);
        assertEquals("2027-01-19",direct.path("latestDeparture").asText());
        assertEquals(1,direct.path("overBy").asInt());
        assertEquals("not_listed",call("us/stay-plan",trip).path("reason").asText());
        trip.put("mode","transit240");
        assertEquals("2026-12-30",call("us/stay-plan",trip).path("latestDeparture").asText());
        trip.put("mode","hainan");
        assertEquals("2027-01-19",call("philippines/stay-plan",trip).path("latestDeparture").asText());
        trip.put("baiyunTransfer","inbound");
        assertFalse(call("philippines/stay-plan",trip).has("latestDeparture"));
        assertEquals("pending",call("laos/stay-plan",data("entryDate","2026-12-17","mode","hainan")).path("status").asText());
        assertEquals("pending",call("de/stay-plan",data("entryDate","2029-01-01","mode","direct")).path("status").asText());
        assertEquals("invalid",call("de/stay-plan",data("entryDate","2027-02-29","mode","direct")).path("status").asText());
    }

    @Test void historyUsesSeparateCountingRulesAndNeverDoubleCounts() throws Exception {
        Map<String,Object> trip = new HashMap<>(data("mode","direct","entryDate","2027-02-01"));
        assertEquals("history_required",call("my/stay-plan",trip).path("reason").asText());
        trip.put("historyConfirmed",true);
        Map<String,Object> prior = data("entryDate","2026-12-01","departureDate","2026-12-31");
        trip.put("stays",Arrays.asList(prior,prior,
                data("entryDate","2026-10-01","departureDate","2026-10-31"),
                data("entryDate","2026-11-01","departureDate","2026-11-15")));
        JsonNode my = call("my/stay-plan",trip);
        assertEquals("2026-08-06",my.path("windowStart").asText());
        assertEquals(74,my.path("used").asInt());
        assertEquals(16,my.path("allowance").asInt());
        assertEquals("2027-02-17",my.path("latestDeparture").asText());
        JsonNode th = call("thailand/stay-plan",trip);
        assertEquals(77,th.path("used").asInt());
        assertEquals("estimate",th.path("status").asText());
        assertEquals("2027-02-13",th.path("estimatedEnd").asText());
        assertFalse(th.has("latestDeparture"));
        trip.put("stays",Arrays.asList(data("entryDate","2026-08-01","departureDate","2026-08-06")));
        assertEquals(1,call("my/stay-plan",trip).path("used").asInt());
        trip.put("stays",Arrays.asList(data("entryDate","2026-09-01","departureDate","2026-12-20")));
        assertEquals("no_balance",call("my/stay-plan",trip).path("reason").asText());
        trip.put("stays",Arrays.asList(data("entryDate","2027-02-01","departureDate","2027-02-02")));
        assertEquals("history_invalid",call("my/stay-plan",trip).path("reason").asText());
    }

    @Test void portsAreAdvisoryAndCannotOverrideThirdCountryOrAreaLimits() throws Exception {
        assertEquals(65,cities.portChoices("en").size());
        assertEquals(24,cities.transitPorts().size());
        Map<String,Object> trip = new HashMap<>(data("entryMode","guided","tripType","transit",
                "passport","ordinary","transitArrival","2026-12-24T15:10","transitDeparture","2027-01-03T23:59",
                "origin","HK","destination","JP","onward",true,"entryPort","成都天府国际机场口岸","exitPort","guangdong-other"));
        trip.put("visitArea","chengdu");
        JsonNode out=call("us",trip);
        assertEquals("pending",out.path("status").asText());
        assertEquals("2027-01-03",out.path("indicativeLatestDeparture").asText());
        assertEquals("listed",out.at("/portReference/entry").asText());
        assertEquals("guangdong",out.at("/portReference/exit").asText());
        assertTrue(out.at("/portReference/areaEn").asText().contains("Leshan"));
        assertFalse(out.at("/portReference/areaZh").asText().contains("九寨沟"));
        trip.put("entryPort","guangdong-other");
        JsonNode unknown = call("us",trip);
        assertEquals("unknown",unknown.at("/portReference/entry").asText());
        assertFalse(unknown.has("indicativeLatestDeparture"));
        assertTrue(unknown.path("messageEn").asText().contains("could not be verified"));
        trip.put("destination","HK");
        assertEquals("not_third_country",call("us",trip).path("reason").asText());
    }

    @Test void bilingualToolsAndExamplesAppearBeforeSecondaryContent() throws Exception {
        for (String lang : Arrays.asList("zh","en")) {
            for (String path : Arrays.asList("/articles/calculate-visafree-stay-days-china",
                    "/articles/china-visafree-multiple-entry-rules","/country/thailand","/country/my")) {
                String html = mvc.perform(get(path).param("lang",lang)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                assertTrue(html.contains("id=\"stay-plan-form\""),path);
                assertEquals(html.indexOf("id=\"plan-entry\""),html.lastIndexOf("id=\"plan-entry\""));
            }
            String html = mvc.perform(get("/country/vietnam/transit").param("lang",lang)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            int example = html.indexOf("zh".equals(lang)?"河内 →":"Hanoi →");
            assertTrue(example>=0 && example<html.indexOf("class=\"pd-trip-action\""));
        }
    }
}
