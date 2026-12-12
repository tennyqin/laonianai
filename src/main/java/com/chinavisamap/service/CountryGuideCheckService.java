package com.chinavisamap.service;

import com.chinavisamap.service.CountryGuideService.Guide;
import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CountryGuideCheckService {

    private final PolicyRuleEngine engine;
    private final CountryGuideService guides;

    public CountryGuideCheckService(PolicyRuleEngine engine, CountryGuideService guides) {
        this.engine = engine;
        this.guides = guides;
    }

    public Map<String, Object> check(Guide guide, Map<String, Object> input) {
        Map<String, Object> trip = new LinkedHashMap<>(input);
        trip.put("entryMode", "guided");
        Map<String, Object> check = engine.evaluate(guide.getCode(), trip, false);
        if (guide.isBilateral() && "agreement_verification".equals(check.get("reason"))) {
            checkThaiHistory(input, check);
        }

        String status = String.valueOf(check.get("status"));
        String reason = String.valueOf(check.get("reason"));
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("status", status);
        output.put("reason", reason);
        output.put("message", guide.getResults().getOrDefault(reason, guide.getResults().get("fallback")));
        String route = (String) check.get("recommendedRoute");
        if (route != null && !"invalid".equals(status)) {
            output.put("route", route);
        }
        switch (reason) {
            case "unilateral_basic_match":
            case "thai_estimate_within":
                output.put("nextStep", "prepare");
                break;
            case "not_third_country":
            case "transit_not_listed":
                output.put("nextStep", "direct");
                break;
            case "visa_purpose":
            case "passport_type":
            case "purpose_not_verified":
            case "duration_exceeded":
            case "thai_estimate_above":
            case "no_direct_rule":
                output.put("nextStep", "visa");
                break;
            default:
                break;
        }
        for (String key : new String[]{"officialSource", "cumulativeSource", "countingSource", "countingStart", "latestDeparture", "estimatedDays"}) {
            if (check.get(key) != null) output.put(key, check.get(key));
        }
        if (!output.containsKey("officialSource")) {
            if ("transit".equals(trip.get("tripType"))) {
                output.put("officialSource", CountryGuideService.TRANSIT_SOURCE);
            } else if (Boolean.TRUE.equals(trip.get("checkHainan"))) {
                output.put("officialSource", engine.countryRule(guide.getCode(), "hainan").get("source"));
            } else {
                output.put("officialSource", guides.policy(guide).get("source"));
            }
        }
        return output;
    }

    private void checkThaiHistory(Map<String, Object> input, Map<String, Object> check) {
        if (!Boolean.TRUE.equals(input.get("passportValid"))) {
            check.put("reason", "passport_validity");
            return;
        }
        if (!Boolean.TRUE.equals(input.get("historyConfirmed"))) {
            check.put("reason", "thai_history_required");
            return;
        }
        int window = (Integer) check.get("cumulativeWindowDays");
        int cap = (Integer) check.get("cumulativeDays");
        int perEntry = (Integer) check.get("perEntryDays");
        int previousDays;
        long plannedDays;
        try {
            LocalDate entry = LocalDate.parse(String.valueOf(input.get("entryDate")));
            LocalDate departure = LocalDate.parse(String.valueOf(input.get("departureDate")));
            plannedDays = ChronoUnit.DAYS.between(entry, departure) + 1;
            previousDays = countEarlierDays(input.get("stays"), entry, window);
        } catch (DateTimeException | IllegalArgumentException e) {
            check.put("status", "invalid");
            check.put("reason", "thai_history_invalid");
            return;
        }

        int estimate = Math.max(0, Math.min(perEntry, cap - previousDays));
        // Count both dates as a conservative planning estimate. The source does not
        // specify single-visit calendar rounding for this bilateral agreement.
        check.put("estimatedDays", estimate);
        check.put("reason", plannedDays <= estimate ? "thai_estimate_within" : "thai_estimate_above");
    }

    private int countEarlierDays(Object stays, LocalDate entry, int window) {
        if (!(stays instanceof List) || ((List<?>) stays).size() > window) throw new IllegalArgumentException();
        LocalDate lookback = entry.minusDays(window);
        Set<LocalDate> days = new HashSet<>();
        for (Object stay : (List<?>) stays) {
            if (!(stay instanceof Map)) throw new IllegalArgumentException();
            Map<?, ?> row = (Map<?, ?>) stay;
            LocalDate start = LocalDate.parse(String.valueOf(row.get("entryDate")));
            LocalDate end = LocalDate.parse(String.valueOf(row.get("departureDate")));
            if (start.isAfter(end) || !end.isBefore(entry)) throw new IllegalArgumentException();
            for (LocalDate day = start.isBefore(lookback) ? lookback : start; !day.isAfter(end); day = day.plusDays(1)) {
                days.add(day);
            }
        }
        return days.size();
    }
}
