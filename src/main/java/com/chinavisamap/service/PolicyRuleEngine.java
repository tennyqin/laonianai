package com.chinavisamap.service;

import com.chinavisamap.entity.CountryDetail;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;

/** Shared, conservative screening rules. Display text is never parsed as legal rules. */
@Service
public class PolicyRuleEngine {
    static final String TRANSIT_COUNTING_SOURCE =
            "https://english.shanghai.gov.cn/en-FAQ/20240513/b72110cf85b1442ea49a45360f3c1fb3.html";
    static final String MUTUAL_STAY_SOURCE = "https://www.nia.gov.cn/n741440/n741577/c1731181/content.html";
    private final CountryCodeResolver resolver;
    private final Map<String,Object> data;
    private final Map<String,Map<String,CountryDetail>> policies = new LinkedHashMap<>();
    private final CityGuideService cityGuides;
    public PolicyRuleEngine(CountryCodeResolver resolver, ObjectMapper mapper, CityGuideService cityGuides) {
        this.cityGuides = cityGuides;
        this.resolver=resolver;
        try {
            data=mapper.readValue(new ClassPathResource("policy-rules.json").getInputStream(),new TypeReference<Map<String,Object>>(){});
            LocalDate.parse(text(data.get("verifiedAsOf")));
            for(String type:Arrays.asList("unilateral","mutual","transit","hainan")) {
                policies.put(type,mapper.readValue(new ClassPathResource(type+".json").getInputStream(),new TypeReference<Map<String,CountryDetail>>(){}));
            }
        } catch(Exception e) { throw new IllegalStateException("Cannot load required policy screening data",e); }
    }
    public String today() { return LocalDate.now(ZoneId.of("Asia/Shanghai")).toString(); }
    public Map<String, String> passportChoices(String lang) {
        Map<String, String> names = new LinkedHashMap<>();
        policies.values().forEach(group -> group.forEach((key, policy) ->
                names.putIfAbsent(resolver.routeCode(key), "zh".equals(lang) ? policy.getNameZh() : policy.getName())));
        Map<String, String> sorted = new LinkedHashMap<>();
        names.entrySet().stream().sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .forEach(e -> sorted.put(e.getKey(), e.getValue()));
        return sorted;
    }

    public String version() { return text(data.get("version")); }
    public String verifiedAsOf(String type) {
        return text(map(map(data.get("defaults")).get(type)).getOrDefault("verifiedAsOf", data.get("verifiedAsOf")));
    }
    public boolean countryExists(String code) { String k=resolver.policyKey(code); return policies.values().stream().anyMatch(m->m.containsKey(k)); }
    public Map<String,Object> rule(CountryDetail p) {
        Map<String,Object> r=new LinkedHashMap<>(map(map(data.get("defaults")).get(p.getPolicyType())));
        r.putAll(map(map(map(data.get("countries")).get(resolver.policyKey(p.getCode()))).get(p.getPolicyType())));
        r.putIfAbsent("verifiedAsOf",data.get("verifiedAsOf"));
        r.put("knownFrom",empty(p.getValidFrom())?data.getOrDefault("knownFrom",data.get("verifiedAsOf")):p.getValidFrom());
        r.put("policyExpiry",text(p.getPolicyExpiry()));
        return r;
    }
    public boolean policyAvailableToday(String code, String type) {
        Map<String,CountryDetail> group=policies.get(type);
        CountryDetail p=group==null?null:group.get(resolver.policyKey(code));
        return p!=null && available(rule(p),LocalDate.parse(today()));
    }

    public Map<String, Object> countryRule(String code, String type) {
        CountryDetail policy = policies.getOrDefault(type, Collections.emptyMap()).get(resolver.policyKey(code));
        return policy == null ? Collections.emptyMap() : Collections.unmodifiableMap(rule(policy));
    }
    public boolean currentDirectRoute(String code) {
        for(String type:Arrays.asList("unilateral","mutual")) {
            CountryDetail p=policies.get(type).get(resolver.policyKey(code));
            if(p!=null && available(rule(p),LocalDate.parse(today()))) return true;
        }
        return false;
    }
    public Map<String,Object> evaluate(String code,Map<String,Object> input,boolean calculate) {
        if(input==null) return result("invalid","input_required","Enter your trip details.","请填写行程。",null);
        if (!calculate && "guided".equals(text(input.get("entryMode")))) return evaluateGuided(code, input);
        if("auto".equals(text(input.get("entryMode")))) {
            Map<String,Object> direct=new LinkedHashMap<>(input); direct.put("entryMode","direct");
            Map<String,Object> answer=evaluate(code,direct,calculate);
            answer.put("recommendedRoute","direct");
            // Do not bypass missing passport/date/purpose checks or an agreement's cumulative rules.
            if(!Arrays.asList("no_direct_rule","duration_exceeded").contains(answer.get("reason")) || calculate) return answer;
            Map<String,Object> transit=new LinkedHashMap<>(input); transit.put("entryMode","transit240");
            if(text(input.get("origin")).isEmpty()||text(input.get("destination")).isEmpty()) {
                if("duration_exceeded".equals(answer.get("reason"))) return answer;
                answer.put("status","pending"); answer.put("needsItinerary",true); return answer;
            }
            Map<String,Object> alternative=evaluate(code,transit,false); alternative.put("recommendedRoute","transit240");
            return alternative;
        }
        boolean generalTransit="transit24".equals(text(input.get("entryMode"))) && Arrays.asList(Locale.getISOCountries()).contains(text(code).toUpperCase(Locale.ROOT)) && !Arrays.asList("CN","HK","MO","TW").contains(text(code).toUpperCase(Locale.ROOT));
        if(!countryExists(code)&&!generalTransit) return result("invalid","unknown_country","No policy data is available for this country.","没有该国籍的政策数据。",null);
        LocalDate entry;
        try { entry = entryDate(input.get("entryDate")); }
        catch (DateTimeException e) { return invalidEntryDate(); }
        String mode=text(input.get("entryMode"));
        if(!Arrays.asList("direct","transit240","transit24","hainan").contains(mode)) return result("invalid","invalid_route","Select an entry route.","请选择入境路径。",null);
        double days;
        try { days=Double.parseDouble(text(input.get("days"))); }
        catch(Exception e) { days=Double.NaN; }
        boolean datedDeparture=false;
        if(!"transit24".equals(mode)&&!text(input.get("departureDate")).isEmpty()) {
            try {
                LocalDate departure=LocalDate.parse(text(input.get("departureDate")));
                if(departure.isBefore(entry)||departure.getYear()>2100) throw new IllegalArgumentException();
                days=java.time.temporal.ChronoUnit.DAYS.between(entry,departure); datedDeparture=true;
            } catch(Exception e) {return result("invalid","invalid_departure_date","Departure must be on or after arrival, using China local dates.","离境日期不得早于入境日期，请使用中国当地日期。",null);}
        }
        if(!Double.isFinite(days)||(datedDeparture?days<0:days<=0)||days>3650||(!"transit24".equals(mode)&&days!=Math.floor(days))) return result("invalid","invalid_duration","Enter a positive whole number of days (hours for 24-hour transit).","请输入有效的整数天数；24小时过境按小时填写。",null);
        String purpose=text(input.get("purpose"));
        if(!Arrays.asList("tourism","business","family","exchange","medical","conference","sports","study_tour","transit","study","work","journalism","other","visit","private_affairs").contains(purpose)) return result("invalid","invalid_purpose","Select a valid purpose.","请选择有效出行事由。",null);
        if(!"transit24".equals(mode) && !"ordinary".equals(text(input.get("passport")))) return result("pending","passport_type","This checker cannot verify diplomatic, official or other travel documents for this route. The general 24-hour transit facility has separate travel-document rules.","本路径不能核验外交、公务或其他旅行证件；一般24小时过境适用独立旅行证件规则。",null);
        if(Arrays.asList("work", "study", "journalism").contains(purpose)) {
            return result("pending", "visa_purpose",
                    "Check the visa and any prior approval required for work, formal study or news reporting before travel.",
                    "来华工作、正式学习或新闻采访报道前，请核对所需签证与事先批准手续。", null);
        }
        if(calculate && !"direct".equals(mode)) return result("pending","calculator_scope","This calculator only supports verified unilateral 30-day entry; it does not calculate transit or bilateral stay limits.","本计算器仅支持已核实的单方面30天规则，不计算过境或双边协定期限。",null);
        String key=resolver.policyKey(code);
        if("transit24".equals(mode)) {
            if(days>24) return result("ineligible","duration_exceeded","The stated transit exceeds 24 hours.","所填过境时间超过24小时。",null);
            Map<String,Object> routeError=checkItinerary(input); if(routeError!=null)return routeError;
            Map<String,Object> out=result("pending","transit24_port_check",
                    "Your stated connection meets the basic time and onward-route conditions. Check that your ports are open to foreign travelers, your travel document is valid and you can stay in the restricted area. Obtain a temporary entry permit from border inspection before leaving that area.",
                    "所填行程符合中转时长和后续路线的基础条件。仍须核对口岸是否对外开放、旅行证件是否有效，以及能否留在口岸限定区域。确需离开时，须先向口岸边检机关申请并取得临时入境许可。",
                    map(map(data.get("defaults")).get("transit")));
            out.put("missingChecks", Arrays.asList("travel_documents", "open_transit_ports", "temporary_entry_permission"));
            return out;
        }
        if("transit240".equals(mode)) {
            CountryDetail p=policies.get("transit").get(key);
            if(p==null) return result("pending","transit_not_listed","This nationality is not in the site's 240-hour list. Check current official eligibility and other routes.","本站240小时名单未列该国籍，请核对官方现行资格及其他路径。",null);
            Map<String,Object> r=rule(p); if(!available(r,entry)) return datePending(r);
            if(!purposes(r).contains(purpose))return result("pending","purpose_not_verified","The selected purpose has not been verified for this route.","所选事由尚未核实适用这条路径。",r);
            if (days > number(r.get("perEntryDays"))) {
                Map<String, Object> out = result("ineligible", "duration_exceeded",
                        "Using the arrival date as the entry date, the planned stay exceeds the 10-day limit counted from 00:00 the next day. Follow the deadline granted by border inspection.",
                        "按所填抵达日期作为入境日，计划停留超出自次日零时起算的10天上限。实际期限以边检准许为准。", r);
                out.put("countingSource", TRANSIT_COUNTING_SOURCE);
                return out;
            }
            Map<String,Object> routeError=checkItinerary(input); if(routeError!=null)return routeError;
            Map<String,Object> out=result("pending","port_area_unverified","Nationality, purpose and A→China→C itinerary screening passed. The entry/exit ports, permitted areas and document conditions have NOT been automatically verified. Check the official port list before booking.","国籍、事由及A→中国→C行程基础检查通过，但入出境口岸、活动区域和证件条件尚未自动核实，请按官方名单核对后再安排出行。",r);
            out.put("missingChecks",Arrays.asList("entry_exit_ports","permitted_areas","travel_documents","admitted_timing","transit_activities"));
            out.put("countingSource", TRANSIT_COUNTING_SOURCE);
            return out;
        }
        if("hainan".equals(mode)) {
            CountryDetail p=policies.get("hainan").get(key);
            if(p==null)return result("pending","hainan_not_listed","This nationality is not in the site's Hainan list; verify current official eligibility.","本站海南名单未列该国籍，请核对官方现行资格。",null);
            Map<String,Object> r=rule(p); if(!available(r,entry))return datePending(r);
            return evaluateHainan(input, r, purpose, entry, (int) days);
        }
        Map<String,Object> deferred=null;
        for(String type:Arrays.asList("unilateral","mutual")) {
            CountryDetail p=policies.get(type).get(key); if(p==null)continue;
            Map<String,Object> r=rule(p);
            if(!available(r,entry)){deferred=datePending(r);continue;}
            if("mutual".equals(type)) {
                if(calculate){deferred=result("pending","calculator_scope","Bilateral counting and cumulative rules are not supported by this calculator.","本计算器不计算双边协定的计时和累计规则。",r);continue;}
                if(!purposes(r).isEmpty()&&!purposes(r).contains(purpose))return result("pending","purpose_not_verified","Check whether the bilateral agreement covers your actual activity.","请核对双边协定是否覆盖你的实际活动。",r);
                if(Boolean.TRUE.equals(r.get("limitsVerified"))&&number(r.get("perEntryDays"))>0&&days>number(r.get("perEntryDays")))return result("ineligible","duration_exceeded","The stated stay exceeds the verified per-entry limit.","所填停留超过已核实的单次上限。",r);
                Map<String,Object> out=result("pending","agreement_verification","A bilateral waiver is listed for this nationality. Confirm the agreement’s document, purpose, counting and stay conditions before travel.","该国籍列有双边互免。请按具体协定核对证件、事由、计时和停留条件。",r);
                if (r.containsKey("perEntryDays")) out.put("perEntryDays", r.get("perEntryDays"));
                if (r.containsKey("cumulativeDays")) {
                    out.put("cumulativeDays", r.get("cumulativeDays"));
                    out.put("cumulativeWindowDays", r.get("cumulativeWindowDays"));
                }
                out.put("missingChecks", Arrays.asList("agreement_conditions", "previous_stays", "travel_documents"));
                if (number(r.get("cumulativeDays")) > 0) out.put("cumulativeSource", MUTUAL_STAY_SOURCE);
                return out;
            }
            if(!purposes(r).contains(purpose)){deferred=result("pending","purpose_not_verified","The selected purpose is not verified under this unilateral rule.","所选事由尚未核实属于该单方面免签规则。",r);continue;}
            if(days>number(r.get("perEntryDays")))return result("ineligible","duration_exceeded","The stated stay exceeds the unilateral 30-day limit; check the appropriate visa route.","所填停留超过单方面30天上限，请核对相应签证路径。",r);
            if(!Boolean.TRUE.equals(input.get("passportValid")))return result("pending","passport_validity","Confirm that your ordinary passport remains valid for your intended stay.","请确认普通护照有效期覆盖拟在华停留时间。",r);
            Map<String,Object> out=result("eligible","unilateral_basic_match","Your dates, travel purpose and passport confirmation match the 30-day rule. Border inspection decides whether to admit you and how long you can stay.","按你的护照确认，所填日期、事由和时长符合记录的单方面规则。此为基础筛查，不保证获准入境，出发前须再次核对官方信息。",r);
            if("next_day_calendar".equals(r.get("countingMethod"))) {
                addUnilateralDeadline(out, entry, r);
                out.put("plannedDeparture",entry.plusDays((int)days).toString());
            }
            return out;
        }
        return deferred!=null?deferred:result("pending","no_direct_rule","No general visa waiver is confirmed for this visit. Check transit or regional exemptions, or review visa options.","当前数据未确认该行程的一般直接免签路径，请核对其他路径或签证指南。",null);
    }

    private Map<String, Object> evaluateHainan(Map<String, Object> input, Map<String, Object> rule,
                                               String purpose, LocalDate entry, int days) {
        if (!purposes(rule).contains(purpose)) {
            return result("pending", "purpose_not_verified", "Check whether the Hainan policy covers your activity.",
                    "请核对海南免签是否覆盖你的实际活动。", rule);
        }
        String transfer = text(input.get("baiyunTransfer"));
        int limit = number(rule.get("perEntryDays"));
        if (!transfer.isEmpty() && !"none".equals(transfer)) {
            if (!Arrays.asList("inbound", "outbound", "both").contains(transfer)) {
                return result("invalid", "invalid_transfer", "Choose when you will connect at Guangzhou Baiyun.",
                        "请选择经广州白云机场中转的行程方向。", rule);
            }
            LocalDate effective = LocalDate.parse(text(rule.get("baiyunTransferFrom")));
            LocalDate firstConnection = "outbound".equals(transfer) ? entry.plusDays(days) : entry;
            if (firstConnection.isBefore(effective)) {
                return result("ineligible", "baiyun_not_effective",
                        "The Hainan exemption allows transfers at Guangzhou Baiyun only from February 1, 2027. Check a direct route through open Hainan ports.",
                        "海南免签经广州白云机场中转自2027年2月1日起实施。请核对从海南开放口岸直接进出的行程。", rule);
            }
            // Even allowing a full 24 hours per transfer, the remainder must fit the Hainan stay.
            int connections = "both".equals(transfer) ? 2 : 1;
            if (days > limit + connections) {
                return result("ineligible", "duration_exceeded",
                        "The itinerary exceeds 30 days in Hainan even after allowing for the selected connections.",
                        "即使扣除所选中转时间，行程仍超过海南免签30天上限。", rule);
            }
            // Mainland dates alone cannot establish the duration of each connection or the stay in Hainan.
            Map<String, Object> out = result("pending", "baiyun_transfer_check",
                    "Confirm the exact times with border inspection. If entering via Guangzhou Baiyun, take a domestic flight to Hainan within 24 hours. If returning via Baiyun, leave China within 24 hours of the transfer. Stay in Guangzhou during each connection and in Hainan for at most 30 days.",
                    "请向边检核实具体时间。如经广州白云机场入境，须在24小时内搭乘国内航班前往海南。回程如经白云机场中转，须在24小时内出境。每次中转期间限在广州市内活动，海南免签停留不超过30天。", rule);
            out.put("missingChecks", Arrays.asList("baiyun_times", "travel_documents"));
            return out;
        }
        if (days > limit) {
            return result("ineligible", "duration_exceeded", "The stated stay exceeds the Hainan 30-day limit.",
                    "所填停留超过海南30天上限。", rule);
        }
        if (Boolean.TRUE.equals(input.get("checkHainan")) && !Boolean.TRUE.equals(input.get("hainanOnly"))) {
            return result("pending", "hainan_scope_required",
                    "Confirm entry and exit through open Hainan ports and a stay within Hainan, or select a Guangzhou Baiyun transfer.",
                    "请确认经海南开放口岸进出且全程在海南省内活动，或选择广州白云机场中转。", rule);
        }
        Map<String, Object> out = result("pending", "hainan_conditions",
                "Your nationality, purpose and duration match the basic Hainan conditions. Check your passport, ports and permitted stay with border inspection.",
                "国籍、事由和时长符合海南免签基础条件。仍须向边检核对护照、口岸及获准停留期限。", rule);
        out.put("missingChecks", Arrays.asList("hainan_ports", "hainan_only", "travel_documents"));
        if ("next_day_calendar".equals(rule.get("countingMethod"))) {
            out.put("indicativeLatestDeparture", entry.plusDays(limit).toString());
            out.put("countingSource", rule.get("countingSource"));
        }
        return out;
    }

    private Map<String, Object> evaluateGuided(String code, Map<String, Object> input) {
        String tripType = text(input.get("tripType"));
        if ("transit".equals(tripType)) return evaluateConnection(code, input);
        if (!"stay".equals(tripType)) {
            return result("invalid", "trip_type_required", "Choose whether you are visiting or connecting through China.",
                    "请选择来中国停留，或经中国前往下一站。", null);
        }
        Map<String, Object> trip = new LinkedHashMap<>(input);
        boolean checkHainan = Boolean.TRUE.equals(input.get("checkHainan"));
        trip.put("entryMode", checkHainan ? "hainan" : "direct");
        if (text(trip.get("passport")).isEmpty()) {
            return result("invalid", "passport_required", "Choose your travel document.", "请选择旅行证件类型。", null);
        }
        Map<String, Object> answer = evaluate(code, trip, false);
        if (checkHainan) {
            answer.put("recommendedRoute", "hainan");
            return answer;
        }
        answer.put("recommendedRoute", "direct");
        if (Arrays.asList("no_direct_rule", "policy_date_unconfirmed", "purpose_not_verified", "agreement_verification")
                .contains(answer.get("reason")) && policies.get("hainan").containsKey(resolver.policyKey(code))) {
            trip.put("entryMode", "hainan");
            trip.remove("baiyunTransfer");
            if ("hainan_conditions".equals(evaluate(code, trip, false).get("reason"))) {
                answer.put("canCheckHainan", true);
            }
        }
        return answer;
    }

    private Map<String, Object> evaluateConnection(String code, Map<String, Object> input) {
        LocalDateTime arrival;
        LocalDateTime departure;
        try {
            arrival = LocalDateTime.parse(text(input.get("transitArrival")));
            departure = LocalDateTime.parse(text(input.get("transitDeparture")));
            entryDate(arrival.toLocalDate());
            entryDate(departure.toLocalDate());
            if (!departure.isAfter(arrival)) throw new DateTimeException("Departure precedes arrival");
        } catch (DateTimeException e) {
            return result("invalid", "invalid_transit_times",
                    "Enter valid arrival and departure times in mainland China, with departure after arrival.",
                    "请填写有效的中国大陆抵达和离开时间，离开时间须晚于抵达时间。", null);
        }

        Duration elapsed = Duration.between(arrival, departure);
        boolean within24Hours = elapsed.compareTo(Duration.ofHours(24)) <= 0;
        boolean shortConnection = within24Hours && !Boolean.TRUE.equals(input.get("checkLongTransit"));
        String route = shortConnection ? "transit24" : "transit240";
        Map<String, Object> trip = new LinkedHashMap<>(input);
        trip.put("entryMode", route);
        trip.put("purpose", "transit");
        trip.put("entryDate", arrival.toLocalDate().toString());
        trip.put("departureDate", shortConnection ? "" : departure.toLocalDate().toString());
        trip.put("days", elapsed.getSeconds() / 3600.0 + elapsed.getNano() / 3_600_000_000_000.0);

        String key = resolver.policyKey(code);
        CountryDetail longTransit = policies.get("transit").get(key);
        Map<String, Object> answer;
        if (!shortConnection && countryExists(code) && longTransit == null) {
            answer = result("pending", "transit_not_listed",
                    "This nationality is outside the site's 240-hour list. Check official eligibility or visa options.",
                    "本站240小时过境名单未列该护照国籍。请核对官方名单或查看签证路径。",
                    map(map(data.get("defaults")).get("transit")));
        } else if (!shortConnection && text(trip.get("passport")).isEmpty()) {
            answer = result("invalid", "passport_required", "Choose your travel document.", "请选择旅行证件类型。", null);
        } else {
            answer = evaluate(code, trip, false);
        }
        if ("port_area_unverified".equals(answer.get("reason"))) {
            answer.put("messageEn", "Your passport nationality and onward route meet the first two checks. Confirm the ports, travel area and documents below.");
            answer.put("messageZh", "国籍和所填后续路线符合240小时过境的基础条件。请继续核对下列条件。");
            answer.put("indicativeLatestDeparture", arrival.toLocalDate().plusDays(number(rule(longTransit).get("perEntryDays"))).toString());
            Map<String,String> checks = cityGuides.transitReference(text(input.get("entryPort")),
                    text(input.get("exitPort")), text(input.get("visitArea")));
            if (!checks.isEmpty()) answer.put("portReference",checks);
            if (checks.containsValue("unknown")) {
                answer.remove("indicativeLatestDeparture");
                answer.put("messageEn", "A port or travel area you selected could not be verified. Check the official list or contact border inspection before booking.");
                answer.put("messageZh", "所选口岸或停留地未能匹配。预订前请核对官方名单或咨询边检。");
            }
        }
        if (shortConnection && "transit24_port_check".equals(answer.get("reason"))
                && longTransit != null && available(rule(longTransit), arrival.toLocalDate())) {
            answer.put("canCheckLongTransit", true);
        }
        answer.put("recommendedRoute", route);
        return answer;
    }

    public Map<String, Object> unilateralDeadline(String code, Map<String, Object> input) {
        LocalDate entry;
        try { entry = entryDate(input == null ? null : input.get("entryDate")); }
        catch (DateTimeException e) { return invalidEntryDate(); }

        CountryDetail policy = policies.get("unilateral").get(resolver.policyKey(code));
        if (policy == null) {
            return result("pending", "calculator_scope", "This calculator uses the verified unilateral 30-day rule.",
                    "本计算器仅适用已核实的单方面30天规则。", null);
        }
        Map<String, Object> rule = rule(policy);
        if (!available(rule, entry)) return datePending(rule);
        if (!Boolean.TRUE.equals(rule.get("limitsVerified")) || !"next_day_calendar".equals(rule.get("countingMethod"))
                || number(rule.get("perEntryDays")) != 30) {
            return result("pending", "calculator_scope", "The counting rule for this policy needs verification.",
                    "这项政策的计时规则仍需核对。", rule);
        }
        Map<String, Object> answer = result("calculated", "unilateral_deadline",
                "This date applies if you qualify for the unilateral waiver and receive the full stay at entry.",
                "以下日期适用于符合单方面免签条件、且入境时获准按完整期限停留的情况。", rule);
        addUnilateralDeadline(answer, entry, rule);
        return answer;
    }

    private LocalDate entryDate(Object value) {
        LocalDate date = LocalDate.parse(text(value));
        if (date.getYear() < 1900 || date.getYear() > 2100) throw new DateTimeException("Date out of range");
        return date;
    }

    private Map<String, Object> invalidEntryDate() {
        return result("invalid", "entry_date_required", "Enter a valid planned entry date.", "请输入有效的计划入境日期。", null);
    }

    private void addUnilateralDeadline(Map<String, Object> answer, LocalDate entry, Map<String, Object> rule) {
        answer.put("countingStart", entry.plusDays(1).toString());
        answer.put("latestDeparture", entry.plusDays(number(rule.get("perEntryDays"))).toString());
        answer.put("timezone", "Asia/Shanghai");
        answer.put("departureNoteEn", "Follow any stay limit granted by immigration and leave by the end of the final permitted day in China time.");
        answer.put("departureNoteZh", "请遵守边检实际准予的停留期限，并在中国时间最后获准停留日结束前出境。");
    }
    private Map<String,Object> checkItinerary(Map<String,Object> input) {
        String a=text(input.get("origin")),c=text(input.get("destination"));
        if(a.isEmpty()||c.isEmpty())return result("invalid","itinerary_required","Select the country/region immediately before China and the next destination after China.","请选择紧邻中国行程的前段出发及后续目的国家或地区。",null);
        // ISO-2 values only. Select options are populated using Java's ISO country list.
        Set<String> codes=new HashSet<>(Arrays.asList(Locale.getISOCountries()));
        if(!codes.contains(a)||!codes.contains(c))return result("invalid","invalid_itinerary","Select recognized countries/regions.","请选择列表中的国家或地区。",null);
        if(a.equals(c)||"CN".equals(a)||"CN".equals(c))return result("ineligible","not_third_country","The stops immediately before and after mainland China must be in different countries or regions. A return to the same country or region does not qualify, even if you use different airports.","紧邻中国大陆的前后两站须属于不同国家或地区。即使更换机场，往返同一国家或地区也不符合第三地条件。",null);
        if(!Boolean.TRUE.equals(input.get("onward")))return result("pending","onward_required","A confirmed onward international ticket specifying the date and seat is required.","须有日期和座位已确定的国际联程客票。",null);
        return null;
    }
    boolean available(Map<String,Object> r,LocalDate date) {
        try {
            if(date.isBefore(LocalDate.parse(text(r.get("knownFrom")))))return false;
            String end=text(r.get("policyExpiry"));
            return end.isEmpty()?Boolean.TRUE.equals(r.get("noPublishedExpiry")):!date.isAfter(LocalDate.parse(end));
        } catch(Exception e) { return false; }
    }
    private Map<String,Object> datePending(Map<String,Object> r) { return result("pending","policy_date_unconfirmed","This dataset does not confirm the policy for the selected entry date. An unknown start or extension is not treated as permission.","本数据未确认所选入境日期适用的政策，未知起始日期或续期不视为已获准。",r); }
    private Map<String,Object> result(String status,String code,String en,String zh,Map<String,Object> rule) {
        Map<String,Object> out=new LinkedHashMap<>();out.put("status",status);out.put("reason",code);out.put("messageEn",en);out.put("messageZh",zh);
        if(rule!=null){
            out.put("officialSource",rule.get("source"));
            out.put("verifiedAsOf",rule.getOrDefault("verifiedAsOf",data.get("verifiedAsOf")));
            if (number(rule.get("minimumPassportMonths")) > 0) out.put("minimumPassportMonths", rule.get("minimumPassportMonths"));
        }
        return out;
    }
    @SuppressWarnings("unchecked") private Map<String,Object> map(Object o) { return o instanceof Map?(Map<String,Object>)o:Collections.emptyMap(); }
    @SuppressWarnings("unchecked") private List<String> purposes(Map<String,Object> r) { return r.get("purposes") instanceof List?(List<String>)r.get("purposes"):Collections.emptyList(); }
    private boolean empty(String s){return s==null||s.trim().isEmpty();}
    private String text(Object o){return o==null?"":String.valueOf(o).trim();}
    private int number(Object o){try{return Integer.parseInt(text(o));}catch(Exception e){return 0;}}
}
