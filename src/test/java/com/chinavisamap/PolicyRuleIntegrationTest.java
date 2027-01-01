package com.chinavisamap;

import com.chinavisamap.entity.CountryPolicy;
import com.chinavisamap.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.http.MediaType;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class PolicyRuleIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired PolicyRuleEngine engine;
    @Autowired CountryCodeResolver resolver;
    @Test void primaryArticleToolsUseExistingCountryAndTopicRelationships() throws Exception {
        Map<String,String> routes=new LinkedHashMap<>();
        routes.put("korea-china-direct-2026","/country/korea?lang=%s&entryMode=auto#stay-calculator");
        routes.put("korea-china-purpose-2026","/country/korea?lang=%s&entryMode=auto#eligibility-checker");
        routes.put("korea-china-transit-2026","/country/korea?lang=%s&entryMode=transit240&purpose=transit#eligibility-checker");
        routes.put("korea-china-hainan-2026","/country/korea?lang=%s&entryMode=hainan#eligibility-checker");
        routes.put("japan-china-transit-2026","/country/jp?lang=%s&entryMode=transit240&purpose=transit#eligibility-checker");
        routes.put("thailand-china-agreement-2026","/country/thailand?lang=%s&entryMode=auto#eligibility-checker");
        routes.put("usa-china-visa-decision-2026","/country/us?lang=%s&entryMode=auto#eligibility-checker");
        for(String lang:Arrays.asList("en","zh")) for(Map.Entry<String,String> entry:routes.entrySet()) {
            MvcResult page=mvc.perform(get("/articles/"+entry.getKey()).param("lang",lang)).andExpect(status().isOk()).andReturn();
            assertEquals(String.format(entry.getValue(),lang),page.getModelAndView().getModel().get("articleCheckerUrl"));
            String html=page.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(html.contains("class=\"article-primary-tool\""));
            mvc.perform(get(String.format(entry.getValue(),lang).split("#")[0])).andExpect(status().isOk());
        }
        MvcResult visa=mvc.perform(get("/articles/usa-china-regular-visa-2026")).andExpect(status().isOk()).andReturn();
        assertEquals("none",visa.getModelAndView().getModel().get("articleToolIntent"));
        assertNull(visa.getModelAndView().getModel().get("articleCheckerUrl"));
        MvcResult generic=mvc.perform(get("/articles/hotel-booking-proof-china-visafree")).andExpect(status().isOk()).andReturn();
        assertNull(generic.getModelAndView().getModel().get("articleCheckerUrl"));
    }
    @Test void policyHeroOpensTheMatchingCheckerAndKeepsAlternativesSecondary() throws Exception {
        Map<String,String> routes=new LinkedHashMap<>();
        routes.put("au/unilateral","direct");routes.put("us/transit","transit240");
        routes.put("sg/mutual","direct");routes.put("us/hainan","hainan");
        for(String lang:Arrays.asList("en","zh")) for(Map.Entry<String,String> route:routes.entrySet()) {
            MvcResult page=mvc.perform(get("/country/"+route.getKey()).param("lang",lang)).andExpect(status().isOk()).andReturn();
            Map<String,Object> model=page.getModelAndView().getModel();
            String url=String.valueOf(model.get("checkerUrl"));
            assertTrue(url.contains("entryMode="+route.getValue()));
            MvcResult checker=mvc.perform(get(url.split("#")[0])).andExpect(status().isOk()).andReturn();
            assertEquals(route.getValue(),checker.getModelAndView().getModel().get("selectedEntryMode"));
            if("transit240".equals(route.getValue()))assertEquals("transit",checker.getModelAndView().getModel().get("selectedPurpose"));
            String html=page.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            String hero=html.substring(html.indexOf("<section class=\"pd-hero\">"),html.indexOf("</section>"));
            assertEquals(1,hero.split("data-action=\"checker_open\"",-1).length-1);
            assertTrue(hero.contains("data-action=\"calculator_open\"")==route.getKey().endsWith("unilateral"));
            assertFalse(html.contains("class=\"pd-faq-a\""));
            assertTrue(html.indexOf("Only connecting through China")>html.indexOf("Detailed rules") || "zh".equals(lang));
        }
    }
    @Test void koreanTripsKeepDatePurposeTransitAndRegionalBoundaries() throws Exception {
        Map<String,Object> t=trip("direct");t.put("days",30);
        assertEquals("eligible",call("korea",t,false).get("status"));
        assertEquals("2026-11-19",call("korea",t,true).get("latestDeparture"));
        t.put("days",31);assertEquals("ineligible",call("korea",t,false).get("status"));
        t.put("days",7);t.put("passportValid",false);assertEquals("passport_validity",call("korea",t,false).get("reason"));
        t.put("passportValid",true);t.put("purpose","study");assertEquals("visa_purpose",call("korea",t,false).get("reason"));
        t.put("purpose","study_tour");assertEquals("eligible",call("korea",t,false).get("status"));
        t.put("entryDate","2029-01-01");assertEquals("policy_date_unconfirmed",call("korea",t,false).get("reason"));
        t=trip("transit240");t.put("origin","KR");t.put("destination","KR");
        assertEquals("not_third_country",call("korea",t,false).get("reason"));
        t.put("destination","JP");assertEquals("port_area_unverified",call("korea",t,false).get("reason"));
        assertEquals("hainan_conditions",call("korea",trip("hainan"),false).get("reason"));
    }
    @Test void homepageStartsWithUniqueCanonicalNationalitiesAndWorksWithoutJavascript() throws Exception {
        for(String lang:Arrays.asList("en","zh")) {
            MvcResult page=mvc.perform(get("/").param("lang",lang)).andExpect(status().isOk()).andReturn();
            List<Map<String,Object>> countries=(List<Map<String,Object>>)page.getModelAndView().getModel().get("checkerCountries");
            Set<String> codes=new HashSet<>();
            for(Map<String,Object> c:countries) {
                String code=String.valueOf(c.get("code"));
                assertTrue(codes.add(code));
                assertEquals(resolver.routeCode(resolver.policyKey(code)),code);
                MvcResult countryPage=mvc.perform(get("/country/"+code).param("lang",lang)).andExpect(status().isOk()).andReturn();
                assertCountrySummaryNotRepeated(countryPage,code+":"+lang);
            }
            String html=page.getResponse().getContentAsString();
            assertTrue(html.contains("id=\"passport-country\""));
            assertTrue(html.contains("/transit-check?lang="+lang));
            mvc.perform(get("/").param("keyword","australia").param("lang",lang))
                    .andExpect(status().isOk()).andExpect(model().attribute("searchHasResults",true));
        }
    }
    private void assertCountrySummaryNotRepeated(MvcResult page,String label) throws Exception {
        Map<String,Object> model=page.getModelAndView().getModel();
        String answer=String.valueOf(model.get("countryDecisionAnswer"));
        String note=String.valueOf(model.get("countryDecisionText"));
        assertFalse(answer.trim().isEmpty(),label);
        assertFalse(note.trim().isEmpty(),label);
        assertNotEquals(answer.replaceAll("\\s+",""),note.replaceAll("\\s+",""),label);
        String html=page.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        java.util.regex.Matcher main=java.util.regex.Pattern.compile("<p class=\"decision-answer\">(.*?)</p>").matcher(html);
        assertTrue(main.find(),label);
        String rendered=main.group(1);
        assertEquals(1,html.split(java.util.regex.Pattern.quote(rendered),-1).length-1,label);
        assertFalse(html.contains("class=\"footer-content-cluster\""),label);
    }
    @Test void ukraineAndMutualCountriesHaveOneConclusionAndActionableNotes() throws Exception {
        for(String code:Arrays.asList("ukraine","us","philippines","my","sg","thailand","au")) {
            for(String lang:Arrays.asList("en","zh")) {
                MvcResult page=mvc.perform(get("/country/"+code).param("lang",lang)).andExpect(status().isOk()).andReturn();
                assertCountrySummaryNotRepeated(page,code+":"+lang);
            }
        }
        MvcResult result=mvc.perform(get("/country/ukraine").param("lang","zh")).andReturn();
        assertTrue(String.valueOf(result.getModelAndView().getModel().get("countryDecisionText")).contains("第三国或地区"));
    }
    @Test void paginationHasItsOwnCanonicalButSearchAndEmptyVariantsStayNoindex() throws Exception {
        for(String lang:Arrays.asList("en","zh")) {
            MvcResult page=mvc.perform(get("/articles").param("lang",lang).param("page","2"))
                    .andExpect(status().isOk()).andExpect(model().attribute("noIndex",false)).andReturn();
            assertEquals("https://chinavisamap.com/articles?lang="+lang+"&page=2",page.getModelAndView().getModel().get("canonicalUrl"));
            Map<?,?> links=(Map<?,?>)page.getModelAndView().getModel().get("hreflang");
            assertEquals("https://chinavisamap.com/articles?lang=en&page=2",links.get("en"));
            mvc.perform(get("/articles").param("keyword","passport").param("page","2"))
                    .andExpect(status().isOk()).andExpect(model().attribute("noIndex",true));
            mvc.perform(get("/articles").param("page","999999999"))
                    .andExpect(status().isOk()).andExpect(model().attribute("noIndex",true));
            mvc.perform(get("/about").param("lang",lang)).andExpect(status().isOk())
                    .andExpect(model().attribute("canonicalUrl","https://chinavisamap.com/about?lang="+lang));
        }
    }
    @Test void automaticRoutePrefersGeneralEntryAndKeepsTransitConditional() throws Exception {
        Map<String,Object> t=trip("auto");
        Map<String,Object> out=call("au",t,false);
        assertEquals("eligible",out.get("status"));assertEquals("direct",out.get("recommendedRoute"));
        out=call("us",t,false);assertEquals("transit240",out.get("recommendedRoute"));
        assertEquals("pending",out.get("status"));assertEquals("port_area_unverified",out.get("reason"));
        t.put("origin","");out=call("us",t,false);assertEquals(true,out.get("needsItinerary"));assertEquals("pending",out.get("status"));
        t.put("purpose","work");assertEquals("visa_purpose",call("au",t,false).get("reason"));
        t=trip("auto");assertEquals("agreement_verification",call("my",t,false).get("reason"));
    }
    @Test void departureDatesAreValidatedAndOverrideManualDays()throws Exception{
        Map<String,Object> t=trip("direct");t.put("days",999);t.put("departureDate","2026-11-19");
        Map<String,Object> out=call("au",t,false);assertEquals("eligible",out.get("status"));assertEquals("2026-11-19",out.get("plannedDeparture"));
        t.put("departureDate","2026-11-20");assertEquals("ineligible",call("au",t,false).get("status"));
        t.put("departureDate","2026-10-20");assertEquals("2026-10-20",call("au",t,false).get("plannedDeparture"));
        t.put("departureDate","2026-10-19");assertEquals("invalid_departure_date",call("au",t,false).get("reason"));
        t.put("departureDate","2026-02-30");assertEquals("invalid",call("au",t,false).get("status"));
    }
    @Test void universalTransitDoesNotRequireCountrySpecificListingOrOrdinaryPassport()throws Exception{
        Map<String,Object> t=trip("transit24");t.put("days",12);t.put("passport","other");
        Map<String,Object> out=call("IN",t,false);assertEquals("transit24_port_check",out.get("reason"));
        assertEquals("pending",out.get("status"));assertNotNull(out.get("officialSource"));
        t.put("days",25);assertEquals("ineligible",call("IN",t,false).get("status"));
        t.put("days",12);t.put("destination","US");assertEquals("not_third_country",call("IN",t,false).get("reason"));
        assertEquals("invalid",call("unknown",t,false).get("status"));
        t=trip("direct");assertEquals("invalid",call("IN",t,false).get("status"));
        for(String code:Arrays.asList("CN","HK","MO","TW"))assertEquals("invalid",call(code,trip("transit24"),false).get("status"));
    }
    @Test void hainanReferenceDateAndSpecificAgreementSourceAreExplicit()throws Exception{
        Map<String,Object> out=call("us",trip("hainan"),false);
        assertEquals("pending",out.get("status"));assertEquals("2026-11-19",out.get("indicativeLatestDeparture"));
        assertTrue(((List<?>)out.get("missingChecks")).contains("hainan_only"));
        Map<String,Object> t=trip("direct");t.put("purpose","medical");out=call("my",t,false);
        assertEquals("agreement_verification",out.get("reason"));assertTrue(String.valueOf(out.get("officialSource")).contains("my.china-embassy.gov.cn"));
        Map<String,Object> config=(Map<String,Object>)mvc.perform(get("/country/us")).andReturn().getModelAndView().getModel().get("eligibilityConfig");
        assertEquals(true,((Map<?,?>)config.get("transit240")).get("verificationRequired"));
        assertEquals(true,((Map<?,?>)config.get("hainan")).get("verificationRequired"));
    }
    @Test void sitemapIncludesEveryArticleOncePerLanguageAndRealModificationDates()throws Exception{
        String xml=mvc.perform(get("/sitemap.xml")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        javax.xml.parsers.DocumentBuilderFactory factory=javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        org.w3c.dom.Document doc=factory.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        org.w3c.dom.NodeList urls=doc.getElementsByTagNameNS("http://www.sitemaps.org/schemas/sitemap/0.9","url");
        Set<String> locations=new HashSet<>();
        for(int i=0;i<urls.getLength();i++){
            org.w3c.dom.Element url=(org.w3c.dom.Element)urls.item(i);
            String loc=url.getElementsByTagNameNS("http://www.sitemaps.org/schemas/sitemap/0.9","loc").item(0).getTextContent();
            boolean hasLocalGuide = loc.matches("https://chinavisamap.com/(ja/china-visa/japan|ko/china-visa/korea|th/china-visa/thailand|country/(jp|korea|thailand)\\?lang=(en|zh))");
            assertTrue(locations.add(loc), loc);
            assertEquals(hasLocalGuide ? 4 : 3, url.getElementsByTagNameNS("http://www.w3.org/1999/xhtml", "link").getLength());
            assertFalse(loc.contains("entryMode"));
        }
        List<Map<String,Object>> articles=mapper.readValue(new org.springframework.core.io.ClassPathResource("articles.json").getInputStream(),List.class);
        assertEquals(99,articles.size());
        assertTrue(locations.contains("https://chinavisamap.com/articles/hainan-visa-free-30-days-guangzhou-transfer?lang=zh"));
        for(Map<String,Object> a:articles)for(String lang:Arrays.asList("en","zh"))assertTrue(locations.contains("https://chinavisamap.com/articles/"+a.get("id")+"?lang="+lang));
        for(String lang:Arrays.asList("en","zh")){
            assertTrue(locations.contains("https://chinavisamap.com/transit-check?lang="+lang));
            mvc.perform(get("/transit-check").param("lang",lang)).andExpect(status().isOk());
            for(int page=2;page<=10;page++){
                assertTrue(locations.contains("https://chinavisamap.com/articles?lang="+lang+"&page="+page),
                        "Missing indexable article page "+page+" for "+lang);
            }
            assertFalse(locations.contains("https://chinavisamap.com/articles?lang="+lang+"&page=11"));
        }
        assertTrue(xml.contains("<lastmod>2026-10-17</lastmod>"));
    }
    @Test void aliasRedirectPreservesCheckerRoute()throws Exception{
        mvc.perform(get("/country/australia").param("entryMode","transit24").param("purpose","transit"))
            .andExpect(status().isMovedPermanently()).andExpect(header().string("Location","/country/au?lang=en&entryMode=transit24&purpose=transit"));
    }
    private Map<String,Object> trip(String mode) {
        Map<String,Object> t=new LinkedHashMap<>();
        t.put("entryDate","2026-10-20");t.put("passport","ordinary");t.put("passportValid",true);
        t.put("purpose","tourism");t.put("days",7);t.put("entryMode",mode);
        t.put("origin","US");t.put("destination","JP");t.put("onward",true);return t;
    }
    private Map<String,Object> call(String code,Map<String,Object> t,boolean calc)throws Exception{
        MvcResult res=mvc.perform(post("/api/eligibility/"+code+(calc?"/calculate":""))
            .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(t)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        return mapper.readValue(res.getResponse().getContentAsByteArray(),Map.class);
    }
    @Test void relatedCountryNamesRemainLocalized() throws Exception {
        MvcResult res=mvc.perform(get("/country/au").param("lang","zh")).andExpect(status().isOk()).andReturn();
        Map names=(Map)res.getModelAndView().getModel().get("relatedCountryNames");
        assertEquals("新西兰",names.get("newzealand"));
        String rendered=res.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String related=rendered.substring(rendered.indexOf("相关国家指南"));
        related=related.substring(0,related.indexOf("</section>"));
        assertTrue(related.contains("新西兰"),related);
        List<Map<String,Object>> articles=mapper.readValue(new org.springframework.core.io.ClassPathResource("articles.json").getInputStream(),List.class);
        for(Map<String,Object> article:articles) for(String lang:Arrays.asList("en","zh")) {
            String html=mvc.perform(get("/articles/"+article.get("id")).param("lang",lang)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(html.contains("class=\"footer-content-cluster\""),String.valueOf(article.get("id")));
        }
    }
    @Test void allRecordedPolicyRoutesAndArticlesRender() throws Exception {
        String sitemap = mvc.perform(get("/sitemap.xml")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        for(String type:Arrays.asList("unilateral","mutual","transit","hainan")) {
            Map<String,Object> countries=mapper.readValue(new org.springframework.core.io.ClassPathResource(type+".json").getInputStream(),Map.class);
            for(String key:countries.keySet()) for(String lang:Arrays.asList("en","zh")) {
                String code=resolver.routeCode(key);
                String html=mvc.perform(get("/country/"+code+"/"+type).param("lang",lang)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(html.contains("<meta name=\"robots\" content=\"index,follow\">"),code+"/"+type+":"+lang);
                assertTrue(sitemap.contains("<loc>https://chinavisamap.com/country/"+code+"/"+type+"?lang="+lang+"</loc>"),code+"/"+type+":"+lang);
                mvc.perform(get("/country/"+code).param("lang",lang)).andExpect(status().isOk());
            }
        }
    }
    @Test void knownUnilateralPurposesAndLimit()throws Exception{
        for(String purpose:Arrays.asList("tourism","conference","sports","study_tour")){
            Map<String,Object> t=trip("direct");t.put("purpose",purpose);
            assertEquals("eligible",call("au",t,false).get("status"));
        }
        Map<String,Object> t=trip("direct");t.put("days",31);
        assertEquals("ineligible",call("au",t,false).get("status"));
        t.put("days",7);t.put("purpose","medical");assertEquals("pending",call("au",t,false).get("status"));
    }
    @Test void entryDatesRespectPublishedUnilateralExtension()throws Exception{
        Map<String,Object> t=trip("direct");t.put("entryDate","2028-12-31");
        for (String code : Arrays.asList("au", "russia", "gb", "jp", "ca")) {
            assertEquals("eligible", call(code, t, false).get("status"), code);
        }
        t.put("entryDate","2029-01-01");
        for (String code : Arrays.asList("au", "russia", "gb", "jp", "ca")) {
            assertEquals("policy_date_unconfirmed", call(code, t, false).get("reason"), code);
        }
        assertEquals("eligible", call("brunei", t, false).get("status"));
        t.put("entryDate","2026-09-01");assertEquals("pending",call("au",t,false).get("status"));
        t.put("entryDate","2026-02-30");assertEquals("invalid",call("au",t,false).get("status"));
    }

    @Test void guidedVisitRequiresActualTripFactsAndKeepsBilateralChecksPending() throws Exception {
        Map<String, Object> trip = trip("guided");
        trip.put("tripType", "stay");
        trip.remove("passport");
        assertEquals("passport_required", call("au", trip, false).get("reason"));
        trip.put("passport", "ordinary");
        trip.put("passportValid", false);
        assertEquals("passport_validity", call("au", trip, false).get("reason"));
        trip.put("passportValid", true);
        assertEquals("eligible", call("au", trip, false).get("status"));
        trip.put("purpose", "work");
        assertEquals("visa_purpose", call("au", trip, false).get("reason"));
        trip.put("purpose", "journalism");
        assertEquals("visa_purpose", call("au", trip, false).get("reason"));
        trip.put("purpose", "tourism");
        Map<String, Object> thailand = call("thailand", trip, false);
        assertEquals("pending", thailand.get("status"));
        assertEquals("agreement_verification", thailand.get("reason"));
        assertEquals(90, thailand.get("cumulativeDays"));
        assertEquals(180, thailand.get("cumulativeWindowDays"));
        assertTrue(String.valueOf(thailand.get("cumulativeSource")).contains("c1731181"));
        trip.put("purpose", "private_affairs");
        Map<String, Object> malaysia = call("my", trip, false);
        assertEquals("pending", malaysia.get("status"));
        assertEquals("agreement_verification", malaysia.get("reason"));
        assertEquals(6, malaysia.get("minimumPassportMonths"));
        assertTrue(String.valueOf(malaysia.get("cumulativeSource")).contains("c1731181"));
    }

    @Test void guidedHainanRequiresTheTravelerToConfirmTheRegionalScope() throws Exception {
        Map<String, Object> trip = trip("guided");
        trip.put("tripType", "stay");
        Map<String, Object> direct = call("indonesia", trip, false);
        assertEquals("no_direct_rule", direct.get("reason"));
        assertEquals(true, direct.get("canCheckHainan"));
        trip.put("checkHainan", true);
        Map<String, Object> missing = call("indonesia", trip, false);
        assertEquals("hainan_scope_required", missing.get("reason"));
        assertNull(missing.get("indicativeLatestDeparture"));
        trip.put("hainanOnly", true);
        Map<String, Object> hainan = call("indonesia", trip, false);
        assertEquals("pending", hainan.get("status"));
        assertEquals("hainan_conditions", hainan.get("reason"));
    }

    @Test void guidedTransitUsesActualTimesAndLeavesPortAndPermitChecksPending() throws Exception {
        Map<String, Object> trip = trip("guided");
        trip.put("tripType", "transit");
        trip.put("origin", "ID");
        trip.put("destination", "SG");
        trip.put("transitArrival", "2026-12-10T22:00");
        trip.put("transitDeparture", "2026-12-11T22:00");
        trip.remove("passport");
        Map<String, Object> shortConnection = call("indonesia", trip, false);
        assertEquals("transit24", shortConnection.get("recommendedRoute"));
        assertEquals("transit24_port_check", shortConnection.get("reason"));
        assertEquals(true, shortConnection.get("canCheckLongTransit"));
        assertTrue(((List<?>) shortConnection.get("missingChecks")).contains("open_transit_ports"));
        assertFalse(((List<?>) shortConnection.get("missingChecks")).contains("entry_exit_ports"));
        assertEquals("transit24_port_check", call("thailand", trip, false).get("reason"));

        trip.put("transitDeparture", "2026-12-11T22:01");
        assertEquals("passport_required", call("indonesia", trip, false).get("reason"));
        assertEquals("transit_not_listed", call("thailand", trip, false).get("reason"));
        trip.put("passport", "ordinary");
        Map<String, Object> longConnection = call("indonesia", trip, false);
        assertEquals("transit240", longConnection.get("recommendedRoute"));
        assertEquals("pending", longConnection.get("status"));
        assertEquals("port_area_unverified", longConnection.get("reason"));
        assertTrue(((List<?>) longConnection.get("missingChecks")).contains("transit_activities"));
        assertTrue(String.valueOf(longConnection.get("countingSource")).startsWith("https://english.shanghai.gov.cn/"));
        trip.put("transitDeparture", "2026-12-20T23:59");
        assertEquals("port_area_unverified", call("indonesia", trip, false).get("reason"));
        trip.put("transitDeparture", "2026-12-21T00:01");
        assertEquals("duration_exceeded", call("indonesia", trip, false).get("reason"));
        trip.put("transitDeparture", "2026-12-11T22:01");
        trip.put("destination", "ID");
        assertEquals("not_third_country", call("indonesia", trip, false).get("reason"));
        trip.put("transitDeparture", "2026-12-10T21:59");
        assertEquals("invalid_transit_times", call("indonesia", trip, false).get("reason"));
    }

    @Test void deadlineUsesOnlyTheEntryDateAndReturnsAConditionalCalculation() throws Exception {
        String path = "/api/eligibility/au/deadline";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"entryDate\":\"2028-12-31\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("calculated")).andExpect(jsonPath("$.latestDeparture").value("2029-01-30"));
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"entryDate\":\"2029-01-01\"}"))
                .andExpect(jsonPath("$.reason").value("policy_date_unconfirmed")).andExpect(jsonPath("$.latestDeparture").doesNotExist());
        mvc.perform(post("/api/eligibility/thailand/deadline").contentType(MediaType.APPLICATION_JSON)
                .content("{\"entryDate\":\"2026-12-31\"}"))
                .andExpect(jsonPath("$.reason").value("calculator_scope")).andExpect(jsonPath("$.latestDeparture").doesNotExist());
    }

    @Test void allListedUnilateralPassportsRespectThePublishedExpiryAndStayLimit() throws Exception {
        Map<String, Object> passports = mapper.readValue(
                new org.springframework.core.io.ClassPathResource("unilateral.json").getInputStream(), Map.class);
        assertEquals(50, passports.size());
        Map<String, Object> visit = trip("guided");
        visit.put("tripType", "stay");
        visit.put("entryDate", "2028-12-31");
        visit.put("departureDate", "2029-01-30");
        for (String country : passports.keySet()) {
            assertEquals("unilateral_basic_match", call(resolver.routeCode(country), visit, false).get("reason"), country);
        }
        visit.put("entryDate", "2029-01-01");
        for (String country : passports.keySet()) {
            String expected = "brunei".equals(country) ? "unilateral_basic_match" : "policy_date_unconfirmed";
            assertEquals(expected, call(resolver.routeCode(country), visit, false).get("reason"), country);
        }
    }
    @Test void calculatorHandlesEndOfYearAndLeapDay()throws Exception{
        Map<String,Object> t=trip("direct");t.put("entryDate","2028-12-31");t.put("days",30);
        Map<String,Object> out=call("au",t,true);
        assertEquals("2029-01-01",out.get("countingStart"));assertEquals("2029-01-30",out.get("latestDeparture"));
        t.put("entryDate","2028-02-28");out=call("brunei",t,true);
        assertEquals("2028-02-29",out.get("countingStart"));assertEquals("2028-03-29",out.get("latestDeparture"));
        t.put("entryDate","2026-10-20");assertEquals("pending",call("my",t,true).get("status"));
    }
    @Test void passportMustBeConfirmed()throws Exception{
        Map<String,Object> t=trip("direct");t.put("passportValid",false);
        assertEquals("pending",call("au",t,false).get("status"));
        t.put("passport","diplomatic");assertEquals("passport_type",call("au",t,false).get("reason"));
    }
    @Test void sameCountryAndMissingTransitEvidenceNeverPass()throws Exception{
        Map<String,Object> t=trip("transit240");t.put("destination","US");
        assertEquals("not_third_country",call("us",t,false).get("reason"));
        t.put("destination","");assertEquals("invalid",call("us",t,false).get("status"));
        t.put("destination","JP");t.put("onward",false);assertEquals("pending",call("us",t,false).get("status"));
    }
    @Test void hongKongAndMacaoAreDistinctRegionsButPortsRemainUnverified()throws Exception{
        Map<String,Object> t=trip("transit240");t.put("origin","HK");t.put("destination","MO");
        Map<String,Object> out=call("us",t,false);assertEquals("port_area_unverified",out.get("reason"));
        assertEquals("pending",out.get("status"));assertNotNull(out.get("missingChecks"));
        t.put("destination","HK");assertEquals("ineligible",call("us",t,false).get("status"));
    }
    @Test void twentyFourHoursIsNotTenDays()throws Exception{
        Map<String,Object> t=trip("transit24");t.put("purpose","transit");t.put("days",24.1);
        assertEquals("ineligible",call("vietnam",t,false).get("status"));
        t.put("days",0.5);assertEquals("pending",call("vietnam",t,false).get("status"));
        t.put("destination","US");assertEquals("ineligible",call("vietnam",t,false).get("status"));
    }
    @Test void malaysiaAndThailandExposeStructuredCumulativeRules()throws Exception{
        for(String code:Arrays.asList("my","thailand")){
            Map<String,Object> out=call(code,trip("direct"),false);
            assertEquals("pending",out.get("status"));assertEquals(30,out.get("perEntryDays"));
            assertEquals(90,out.get("cumulativeDays"));assertEquals(180,out.get("cumulativeWindowDays"));
        }
    }
    @Test void bilateralListDoesNotSupplyUnverifiedPerEntryLimits() throws Exception {
        Map<String, Object> result = call("al", trip("direct"), false);
        assertEquals("agreement_verification", result.get("reason"));
        assertFalse(result.containsKey("perEntryDays"));
        assertFalse(engine.countryRule("al", "mutual").containsKey("perEntryDays"));
    }
    @Test void surinameUsesTheOrdinaryPassportEffectiveDate() throws Exception {
        Map<String, Object> input = trip("direct");
        input.put("entryDate", "2021-04-30");
        assertEquals("policy_date_unconfirmed", call("suriname", input, false).get("reason"));
        input.put("entryDate", "2021-05-01");
        assertEquals("agreement_verification", call("suriname", input, false).get("reason"));
    }
    @Test void expandedHainanListMatchesCountryChoicesAndDoesNotExpandNationalEntry() throws Exception {
        Map<String, Object> home = mvc.perform(get("/")).andReturn().getModelAndView().getModel();
        List<Map<String, Object>> countries = (List<Map<String, Object>>) home.get("checkerCountries");
        assertEquals(108, countries.size());
        Set<String> listed = new HashSet<>();
        for (Map<String, Object> country : countries) {
            if (((List<?>) country.get("routeTypes")).contains("hainan")) listed.add((String) country.get("code"));
        }
        assertEquals(81, listed.size());
        String sitemap = mvc.perform(get("/sitemap.xml")).andReturn().getResponse().getContentAsString();
        for (String iso : "md la tl np jo pg ck fm vu nu nr ki tt ni bo gy jm tn tz zm".split(" ")) {
            String code = resolver.routeCode(resolver.policyKey(iso));
            assertTrue(listed.contains(code), iso);
            assertTrue(sitemap.contains("/country/" + code + "/hainan?lang=zh"), code);
            assertEquals("2026-12-18", engine.countryRule(code, "hainan").get("knownFrom"));
            Map<String, Object> trip = trip("hainan");
            trip.put("entryDate", "2026-12-17");
            assertEquals("policy_date_unconfirmed", engine.evaluate(iso, trip, false).get("reason"), iso);
            trip.put("entryDate", "2026-12-18");
            Map<String, Object> result = engine.evaluate(iso, trip, false);
            assertEquals("hainan_conditions", result.get("reason"), iso);
            assertTrue(result.get("officialSource").toString().contains("c1832135"));
            trip.put("entryMode", "direct");
            assertEquals("no_direct_rule", engine.evaluate(iso, trip, false).get("reason"), iso);
            trip.put("entryMode", "transit240");
            assertEquals("transit_not_listed", engine.evaluate(iso, trip, false).get("reason"), iso);
        }
    }

    @Test void hainanLimitsAndBaiyunTransfersUseSeparateEffectiveDates() throws Exception {
        Map<String, Object> input = trip("guided");
        input.put("tripType", "stay");
        input.put("checkHainan", true);
        input.put("entryDate", "2026-12-18");
        input.put("days", 30);
        input.put("purpose", "medical");
        assertEquals("hainan_scope_required", call("laos", input, false).get("reason"));
        input.put("hainanOnly", true);
        assertEquals("2027-01-17", call("laos", input, false).get("indicativeLatestDeparture"));
        input.put("days", 31);
        assertEquals("duration_exceeded", call("laos", input, false).get("reason"));
        input.put("days", 1);
        input.put("entryDate", "2027-01-31");
        input.put("hainanOnly", false);
        for (String direction : Arrays.asList("inbound", "both")) {
            input.put("baiyunTransfer", direction);
            assertEquals("baiyun_not_effective", call("laos", input, false).get("reason"));
        }
        input.put("baiyunTransfer", "outbound");
        assertEquals("baiyun_transfer_check", call("laos", input, false).get("reason"));
        input.put("entryDate", "2027-02-01");
        input.put("baiyunTransfer", "both");
        Map<String, Object> result = call("laos", input, false);
        assertEquals("pending", result.get("status"));
        assertEquals("baiyun_transfer_check", result.get("reason"));
        assertFalse(result.containsKey("indicativeLatestDeparture"));
        input.put("days", 33);
        assertEquals("duration_exceeded", call("laos", input, false).get("reason"));
        input.put("days", 1);
        input.put("purpose", "journalism");
        assertEquals("visa_purpose", call("laos", input, false).get("reason"));
    }

    @Test void hainanIsNeverGeneralMainlandApproval()throws Exception{
        Map<String,Object> t=trip("hainan");assertEquals("pending",call("vietnam",t,false).get("status"));
        t.put("days",31);assertEquals("ineligible",call("vietnam",t,false).get("status"));
    }
    @Test void invalidNumbersAndUnknownCountriesAreSafe()throws Exception{
        for(Object days:Arrays.asList(0,-1,7.5,"NaN","Infinity",4000)){
            Map<String,Object> t=trip("direct");t.put("days",days);assertEquals("invalid",call("au",t,false).get("status"));
        }
        assertEquals("invalid",call("unknown",trip("direct"),false).get("status"));
    }
    @Test void canonicalAndLegacyUrlsStillWork()throws Exception{
        mvc.perform(get("/country/australia").param("lang","en")).andExpect(status().isMovedPermanently()).andExpect(header().string("Location","/country/au?lang=en"));
        mvc.perform(get("/country/usa/transit").param("lang","zh")).andExpect(status().isMovedPermanently());
        mvc.perform(get("/sitemap.xml")).andExpect(status().isOk());
        mvc.perform(get("/robots.txt")).andExpect(status().isOk());
    }
    @Test void allLegacyCountryPagesRenderAndUseMergedSources()throws Exception{
        String[] codes={"au","us","gb","my","sg","jp","de","al","pl","cz","canada"};
        for(String code:codes)for(String lang:Arrays.asList("en","zh")){
            mvc.perform(get("/country/"+code).param("lang",lang)).andExpect(status().isOk());
        }
        MvcResult result=mvc.perform(get("/country/au/unilateral").param("lang","zh")).andExpect(status().isOk()).andReturn();
        CountryPolicy p=(CountryPolicy)result.getModelAndView().getModel().get("policy");
        assertEquals("https://cs.mfa.gov.cn/lh/lhqz_149493/cjwd/",p.getOfficialSource());
        assertTrue(result.getResponse().getContentAsString().contains("#stay-calculator"));
        mvc.perform(get("/articles/calculate-visafree-stay-days-china").param("lang","en")).andExpect(status().isOk());
    }
}
