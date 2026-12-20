package com.chinavisamap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class CountryGuideIntegrationTest {
    @Autowired MockMvc mvc;

    @Test
    void guidesAreDiscoverableWithReciprocalCountryLanguageLinks() throws Exception {
        String[][] pages = {
                {"ja", "japan", "jp", "日本のパスポート"},
                {"ko", "korea", "korea", "한국 여권"},
                {"th", "thailand", "thailand", "คนไทยไปจีน"}
        };
        for (String[] page : pages) {
            String path = "/" + page[0] + "/china-visa/" + page[1];
            mvc.perform(get(path).param("utm_source", "test")).andExpect(status().isOk())
                    .andExpect(content().string(containsString("lang=\"" + page[0] + "\"")))
                    .andExpect(content().string(containsString("rel=\"canonical\" href=\"https://chinavisamap.com" + path + "\"")))
                    .andExpect(content().string(containsString(page[3])))
                    .andExpect(content().string(containsString("G-829K3T2NNP")))
                    .andExpect(content().string(containsString("id=\"preparation\"")))
                    .andExpect(content().string(containsString("https://s.nia.gov.cn/ArrivalCardFillingPC/")))
                    .andExpect(content().string(containsString("/country/" + page[2] + "?lang=zh")));
            mvc.perform(get("/country/" + page[2]).param("lang", "en")).andExpect(status().isOk())
                    .andExpect(content().string(containsString("https://chinavisamap.com" + path)));
            mvc.perform(get("/sitemap.xml")).andExpect(content().string(containsString("<loc>https://chinavisamap.com" + path + "</loc>")));
            mvc.perform(get("/")).andExpect(content().string(containsString("href=\"" + path + "\"")));
        }
        mvc.perform(get("/ja/china-visa/korea")).andExpect(status().isNotFound());
    }

    @Test
    void unilateralResultsHaveLocalizedTextAndRespectThePolicyDateAndPassport() throws Exception {
        check("ja/japan", visit("2028-12-01", "2028-12-31", true, ""))
                .andExpect(jsonPath("$.reason").value("unilateral_basic_match"))
                .andExpect(jsonPath("$.route").value("direct"))
                .andExpect(jsonPath("$.nextStep").value("prepare"))
                .andExpect(jsonPath("$.countingStart").value("2028-12-02"))
                .andExpect(jsonPath("$.latestDeparture").value("2028-12-31"))
                .andExpect(jsonPath("$.message", containsString("日本")));
        check("ko/korea", visit("2029-01-01", "2029-01-10", true, ""))
                .andExpect(jsonPath("$.reason").value("policy_date_unconfirmed"))
                .andExpect(jsonPath("$.latestDeparture").doesNotExist());
        check("ko/korea", visit("2028-12-01", "2028-12-03", false, ""))
                .andExpect(jsonPath("$.reason").value("passport_validity"))
                .andExpect(jsonPath("$.message", containsString("여권")));
        check("ko/korea", visit("2028-12-01", "2028-12-03", true, "").replace("tourism", "work"))
                .andExpect(jsonPath("$.reason").value("visa_purpose"))
                .andExpect(jsonPath("$.nextStep").value("visa"));
    }

    @Test
    void roundTripTransitResultPointsBackToDirectEntryAndOfficialTransitRules() throws Exception {
        check("ja/japan", "{\"tripType\":\"transit\",\"passport\":\"ordinary\","
                + "\"transitArrival\":\"2027-04-01T10:00\",\"transitDeparture\":\"2027-04-01T15:00\","
                + "\"origin\":\"JP\",\"destination\":\"JP\",\"onward\":true}")
                .andExpect(jsonPath("$.reason").value("not_third_country"))
                .andExpect(jsonPath("$.route").value("transit24"))
                .andExpect(jsonPath("$.nextStep").value("direct"))
                .andExpect(jsonPath("$.officialSource", containsString("c1731205")));
    }

    @Test
    void thaiHistoryCountsUniqueDaysAndNeverReturnsAnAdmissionOrDeadline() throws Exception {
        String history = ",\"historyConfirmed\":true,\"stays\":["
                + "{\"entryDate\":\"2026-11-01\",\"departureDate\":\"2026-12-31\"},"
                + "{\"entryDate\":\"2026-11-22\",\"departureDate\":\"2026-12-31\"}]";
        check("th/thailand", visit("2027-01-11", "2027-02-09", true, history))
                .andExpect(jsonPath("$.reason").value("thai_estimate_above"))
                .andExpect(jsonPath("$.estimatedDays").value(29))
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.latestDeparture").doesNotExist());
        check("th/thailand", visit("2027-01-11", "2027-01-19", true, ""))
                .andExpect(jsonPath("$.reason").value("thai_history_required"))
                .andExpect(jsonPath("$.estimatedDays").doesNotExist());
        check("th/thailand", visit("2027-01-11", "2027-01-19", true, history.replace("2026-12-31", "2027-01-12")))
                .andExpect(jsonPath("$.reason").value("thai_history_invalid"));
    }

    @Test
    void localizedGuidesShowBaiyunTransferDatesAndConditions() throws Exception {
        String extra = ",\"checkHainan\":true,\"baiyunTransfer\":\"inbound\"";
        for (String guide : new String[]{"ja/japan", "ko/korea", "th/thailand"}) {
            check(guide, visit("2027-01-31", "2027-02-03", true, extra))
                    .andExpect(jsonPath("$.reason").value("baiyun_not_effective"))
                    .andExpect(jsonPath("$.message", containsString("2027")));
            check(guide, visit("2027-02-01", "2027-02-03", true, extra))
                    .andExpect(jsonPath("$.reason").value("baiyun_transfer_check"))
                    .andExpect(jsonPath("$.message", containsString("24")))
                    .andExpect(jsonPath("$.officialSource", containsString("c1832135")));
        }
    }

    private ResultActions check(String route, String input) throws Exception {
        String[] segments = route.split("/");
        return mvc.perform(post("/" + segments[0] + "/china-visa/" + segments[1] + "/check")
                .contentType(MediaType.APPLICATION_JSON).content(input))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("messageEn"))));
    }

    private String visit(String entry, String departure, boolean valid, String extra) {
        return "{\"tripType\":\"stay\",\"purpose\":\"tourism\",\"passport\":\"ordinary\","
                + "\"entryDate\":\"" + entry + "\",\"departureDate\":\"" + departure
                + "\",\"passportValid\":" + valid + extra + "}";
    }
}
