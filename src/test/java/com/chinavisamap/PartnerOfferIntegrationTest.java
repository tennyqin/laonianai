package com.chinavisamap;

import com.chinavisamap.service.PartnerOfferService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PartnerOfferIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired PartnerOfferService offers;

    @Test
    @SuppressWarnings("unchecked")
    void pilotOffersRenderOnBothLanguagesOfTheTwoCityPages() throws Exception {
        String[][] cases = {
                {"zhangjiajie", "en", "Zhangjiajie National Forest Park Ticket", "zhangjiajie-national-forest-park-ticket", "en-US"},
                {"zhangjiajie", "zh", "张家界国家森林公园门票（可选百龙天梯）", "zhangjiajie-national-forest-park-ticket", "zh-CN"},
                {"shanghai", "en", "Shanghai Disneyland Ticket", "shanghai-disneyland-ticket", "en-US"},
                {"shanghai", "zh", "上海迪士尼乐园门票", "shanghai-disneyland-ticket", "zh-CN"}
        };
        for (String[] item : cases) {
            MvcResult result = mvc.perform(get("/city/" + item[0]).param("lang", item[1]))
                    .andExpect(status().isOk()).andReturn();
            Map<String, Object> model = result.getModelAndView().getModel();
            List<Map<String, String>> pageOffers = (List<Map<String, String>>) model.get("partnerOffers");
            assertEquals(1, pageOffers.size(), item[0] + "/" + item[1]);
            Map<String, String> offer = pageOffers.get(0);
            assertEquals(item[3], offer.get("id"));
            assertEquals(item[2], offer.get("title"));
            assertTrue(offer.get("link").startsWith("https://affiliate.klook.com/redirect?aid=150588"));
            assertTrue(offer.get("link").contains("%2F" + item[4] + "%2F"));

            String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertTrue(html.contains("id=\"partner-offers\""), item[0]);
            assertTrue(html.contains(item[2]), item[0]);
            assertEquals(1, html.split("class=\"partner-card\"", -1).length - 1, item[0]);
            assertTrue(html.contains("href=\"" + offer.get("link").replace("&", "&amp;") + "\""), item[0]);
            assertTrue(html.contains("target=\"_blank\""));
            assertTrue(html.contains("rel=\"sponsored noopener noreferrer\""));
            assertTrue(html.contains("data-action=\"affiliate_click\""));
            assertTrue(html.contains("data-affiliate-product=\"" + item[3] + "\""));
            assertTrue(html.contains("data-affiliate-placement=\"city_partner_offers\""));
            assertTrue(html.contains(item[1].equals("en")
                    ? "we may earn a commission if you book through them, at no extra cost to you"
                    : "我们可能获得佣金，你不会因此多付费用"));
            assertTrue(html.contains("href=\"/about?lang=" + item[1] + "#partner-disclosure\""));

            int experience = html.indexOf("id=\"experience\"");
            int module = html.indexOf("id=\"partner-offers\"");
            int prepare = html.indexOf("id=\"prepare\"");
            assertTrue(experience > 0 && module > experience && prepare > module, item[0]);
        }
    }

    @Test
    void offersDoNotLeakToOtherCitiesGuidesOrPolicyPages() throws Exception {
        for (String path : new String[]{
                "/city/beijing?lang=en", "/city/chengdu?lang=zh", "/city/suzhou?lang=en",
                "/?lang=en", "/cities?lang=zh", "/country/us?lang=en", "/country/us/transit?lang=zh",
                "/articles/hotel-booking-proof-china-visafree?lang=en", "/transit-check?lang=en",
                "/visa-guide?lang=zh", "/ja/china-visa/japan"}) {
            String html = mvc.perform(get(path)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertFalse(html.contains("id=\"partner-offers\""), path);
            assertFalse(html.contains("data-action=\"affiliate_click\""), path);
        }
        assertTrue(offers.forCity("beijing", "en").isEmpty());
        assertTrue(offers.forCity("", "zh").isEmpty());
    }

    @Test
    void aboutPageAndFooterExplainTheCommercialRelationship() throws Exception {
        for (String lang : new String[]{"en", "zh"}) {
            String html = mvc.perform(get("/about").param("lang", lang))
                    .andExpect(status().isOk()).andReturn()
                    .getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertTrue(html.contains("id=\"partner-disclosure\""), lang);
            assertTrue(html.contains("Klook"), lang);
            assertTrue(html.contains("href=\"/about?lang=" + lang + "#partner-disclosure\""), lang);
            assertTrue(html.contains(lang.equals("en")
                    ? "Partner links and commissions" : "推广链接与佣金披露"));
        }
    }
}
