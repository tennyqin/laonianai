package com.chinavisamap.service;

import org.springframework.stereotype.Service;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Calendar projections only. A planning date is never a border decision. */
@Service
public class StayPlanner {
    private final PolicyRuleEngine rules;
    private final CountryCodeResolver resolver;

    public StayPlanner(PolicyRuleEngine rules, CountryCodeResolver resolver) {
        this.rules = rules;
        this.resolver = resolver;
    }

    public Map<String, Object> plan(String code, Map<String, Object> request) {
        String key = resolver.policyKey(code);
        String mode = String.valueOf(request.get("mode"));
        if (!Arrays.asList("direct","hainan","transit240").contains(mode)) return error("route");
        if ("hainan".equals(mode) && !"none".equals(request.getOrDefault("baiyunTransfer","none"))) {
            return unavailable("transfer_unverified");
        }
        LocalDate entry;
        LocalDate departure = null;
        try {
            entry = date(request.get("entryDate"));
            if (request.get("departureDate") != null && !"".equals(request.get("departureDate"))) {
                departure = date(request.get("departureDate"));
                if (departure.isBefore(entry)) return error("dates");
            }
        } catch (DateTimeException e) {
            return error("dates");
        }
        String type = "direct".equals(mode) ?
                (rules.countryRule(key,"unilateral").isEmpty() ? "mutual" : "unilateral")
                : "transit240".equals(mode) ? "transit" : "hainan";
        Map<String,Object> rule = rules.countryRule(key, type);
        if (rule.isEmpty()) return unavailable("not_listed");
        if (!rules.available(rule, entry)) return unavailable("policy_date_unconfirmed");
        Map<String,Object> out = new LinkedHashMap<>();
        out.put("source",rule.get("source"));
        out.put("verifiedAsOf",rule.get("verifiedAsOf"));
        out.put("type", type);
        if (!Boolean.TRUE.equals(rule.get("limitsVerified")) || !(rule.get("perEntryDays") instanceof Number)) {
            out.putAll(unavailable("agreement_verification"));
            return out;
        }
        int maximum = ((Number) rule.get("perEntryDays")).intValue();
        int allowance = maximum;
        boolean conservative = "thailand".equals(key) && "mutual".equals(type);
        if (!conservative && !"next_day_calendar".equals(rule.get("countingMethod"))) {
            return unavailable("counting_unconfirmed");
        }
        if ("mutual".equals(type)) {
            if (!Boolean.TRUE.equals(request.get("historyConfirmed"))) return error("history_required");
            int window = (int) rule.get("cumulativeWindowDays");
            int cap = (int) rule.get("cumulativeDays");
            int used;
            try {
                used = previousDays(request.get("stays"),entry,window,conservative);
            } catch (DateTimeException | IllegalArgumentException e) {
                return error("history_invalid");
            }
            // The NIA limits this visit to the balance at entry. Do not unlock extra
            // days when older visits drop out of the rolling window during this stay.
            int balance = Math.max(0,cap-used);
            allowance = Math.min(maximum,balance);
            out.put("used",used);
            out.put("remaining",balance);
            out.put("cumulativeSource", PolicyRuleEngine.MUTUAL_STAY_SOURCE);
            out.put("windowStart",entry.minusDays(window - (conservative ? 0 : 1)).toString());
            out.put("estimate",conservative);
        }
        out.put("allowance",allowance);
        out.put("status",conservative ? "estimate" : "calculated");
        if (allowance == 0) {
            out.put("reason","no_balance");
            return out;
        }
        LocalDate start = conservative ? entry : entry.plusDays(1);
        LocalDate end = start.plusDays(allowance-1);
        out.put("countingStart",start.toString());
        out.put(conservative ? "estimatedEnd" : "latestDeparture", end.toString());
        if ("transit".equals(type)) out.put("countingSource",PolicyRuleEngine.TRANSIT_COUNTING_SOURCE);
        if (rule.get("countingSource") != null) out.put("countingSource",rule.get("countingSource"));
        if (departure != null) out.put("overBy", Math.max(0L, ChronoUnit.DAYS.between(end,departure)));
        out.put("reason","stay_projection");
        return out;
    }

    static int previousDays(Object rows, LocalDate entry, int window, boolean conservative) {
        if (!(rows instanceof List) || ((List<?>) rows).size()>window) throw new IllegalArgumentException();
        // Malaysia explicitly counts from the day after arrival. The Thai estimate
        // deliberately includes both endpoints and looks back a full 180 prior days.
        LocalDate from = entry.minusDays(window - (conservative ? 0 : 1));
        Set<LocalDate> used = new HashSet<>();
        for (Object row : (List<?>) rows) {
            if (!(row instanceof Map)) throw new IllegalArgumentException();
            Map<?,?> stay = (Map<?,?>) row;
            LocalDate start = date(stay.get("entryDate"));
            LocalDate end = date(stay.get("departureDate"));
            if (end.isBefore(start) || !end.isBefore(entry)) throw new IllegalArgumentException();
            if (!conservative) start = start.plusDays(1);
            for (LocalDate day = start.isBefore(from) ? from : start; !day.isAfter(end); day=day.plusDays(1)) {
                used.add(day);
            }
        }
        return used.size();
    }

    private static LocalDate date(Object value) {
        LocalDate parsed = LocalDate.parse(String.valueOf(value));
        if (parsed.getYear()<1900 || parsed.getYear()>2100) throw new DateTimeException("Date out of range");
        return parsed;
    }

    private static Map<String,Object> error(String reason) {
        Map<String,Object> out = new LinkedHashMap<>();
        out.put("status","invalid");
        out.put("reason",reason);
        return out;
    }

    private static Map<String,Object> unavailable(String reason) {
        Map<String,Object> out = error(reason);
        out.put("status","pending");
        return out;
    }
}
