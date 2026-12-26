package com.chinavisamap.service;

import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.time.DateTimeException;
import java.util.*;

/** Compare a mainland tourist itinerary with separate entry policies. No grant of admission. */
@Service
public class CityTripService {
    private final PolicyRuleEngine rules;
    private final CityGuideService cities;
    private final CountryCodeResolver resolver;

    public CityTripService(PolicyRuleEngine rules, CityGuideService cities, CountryCodeResolver resolver) {
        this.rules = rules;
        this.cities = cities;
        this.resolver = resolver;
    }

    // The dated NIA regional policy describes the Guilin group exemption as of this date.
    private static final LocalDate GUILIN_VERIFIED_FROM = LocalDate.of(2026, 8, 20);
    // Only the ten nationalities in the published Guilin group policy.
    private static final Set<String> GUILIN = new HashSet<>(Arrays.asList("malaysia","indonesia","thailand",
            "philippines","singapore","brunei","vietnam","laos","myanmar","cambodia"));
    private static final Set<String> OUTSIDE = new HashSet<>(Arrays.asList("jiuzhaigou","snow-town","shangri-la"));
    private static final Set<String> REGIONS = new HashSet<>(Arrays.asList(Locale.getISOCountries()));

    public Map<String,String> passports(String lang) {
        Map<String,String> out = new LinkedHashMap<>(rules.passportChoices(lang));
        out.putIfAbsent("cambodia","zh".equals(lang)?"柬埔寨":"Cambodia");
        out.putIfAbsent("myanmar","zh".equals(lang)?"缅甸":"Myanmar");
        Map<String,String> sorted = new LinkedHashMap<>();
        out.entrySet().stream().sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .forEach(e -> sorted.put(e.getKey(), e.getValue()));
        return sorted;
    }

    public Map<String,String> sideTrips(String lang) {
        Map<String,String> names = new LinkedHashMap<>();
        boolean zh="zh".equals(lang);
        names.put("leshan",zh?"乐山":"Leshan");
        names.put("jiuzhaigou",zh?"九寨沟":"Jiuzhaigou");
        names.put("snow-town",zh?"中国雪乡":"China Snow Town");
        names.put("yangshuo",zh?"阳朔":"Yangshuo");
        names.put("dali",zh?"大理":"Dali");
        names.put("lijiang",zh?"丽江":"Lijiang");
        names.put("shangri-la",zh?"香格里拉":"Shangri-La");
        return names;
    }

    public String passport(String raw) {
        String code=resolver.routeCode(resolver.policyKey(raw));
        if ("other".equals(code) || passports("en").containsKey(code)) return code;
        return "";
    }

    public boolean group(String code) { return GUILIN.contains(resolver.policyKey(code)); }

    public Map<String,String> markers(String code) {
        Map<String,String> map=new LinkedHashMap<>();
        boolean direct=rules.currentDirectRoute(code);
        boolean transit=rules.policyAvailableToday(code,"transit");
        boolean island=rules.policyAvailableToday(code,"hainan");
        for (CityGuideService.City city:cities.all()) {
            boolean regional=(city.hainan() && island) || ("guilin".equals(city.slug) && group(code));
            map.put(city.slug,code.isEmpty()?"neutral":direct?"general":transit?"transit":regional?"regional":"review");
        }
        return map;
    }

    public Map<String,Object> compare(Map<String,Object> input) {
        String code=passport(String.valueOf(input.get("country")));
        String origin=String.valueOf(input.get("origin")), next=String.valueOf(input.get("destination"));
        LocalDate entry;
        int days;
        try {
            days=Integer.parseInt(String.valueOf(input.get("days")));
            entry=LocalDate.parse(String.valueOf(input.get("entryDate")));
        } catch (DateTimeException | NumberFormatException ex) { return invalid(); }
        if (code.isEmpty() || days<1 || days>365 || entry.getYear()<1900 || entry.getYear()>2100
                || !REGIONS.contains(origin) || !REGIONS.contains(next) || "CN".equals(origin) || "CN".equals(next)
                || !(input.get("cities") instanceof List)) return invalid();
        List<?> stops=(List<?>)input.get("cities");
        if (stops.isEmpty() || stops.size()>cities.all().size()+sideTrips("en").size()) return invalid();
        boolean island=true, guilin=true;
        List<String> outside=new ArrayList<>();
        Map<String,String> side=sideTrips("en");
        Set<String> seen=new LinkedHashSet<>();
        for (Object value:stops) {
            if (!(value instanceof String) || !seen.add((String)value)) return invalid();
            String slug=(String)value;
            CityGuideService.City city=cities.find(slug);
            if (city==null && !side.containsKey(slug)) return invalid();
            island &= city!=null && city.hainan();
            guilin &= "guilin".equals(slug) || "yangshuo".equals(slug);
            if (OUTSIDE.contains(slug)) outside.add(slug);
        }
        Map<String,Object> result=new LinkedHashMap<>();
        Map<String,Object> request=new HashMap<>();
        request.put("entryMode","direct");
        request.put("entryDate",entry.toString());
        request.put("days",days);
        request.put("purpose","tourism");
        request.put("passport","ordinary");
        boolean validPassport = Boolean.TRUE.equals(input.get("passportValid"));
        request.put("passportValid", validPassport);
        result.put("passportValid", validPassport);
        boolean known=rules.countryExists(code);
        result.put("known",known);
        if (known) result.put("direct",rules.evaluate(code,request,false));
        if (!rules.countryRule(code,"hainan").isEmpty()) {
            request.put("entryMode","hainan");
            // Transit selectors only cover the 65 designated transit ports. An unlisted
            // port might still be open for Hainan entry, so require separate confirmation.
            boolean conflictingPort = conflictsWithHainan(input.get("entryPort"))
                    || conflictsWithHainan(input.get("exitPort"));
            request.put("checkHainan", true);
            request.put("hainanOnly", island && !conflictingPort && Boolean.TRUE.equals(input.get("hainanOnly")));
            result.put("conflictingPort", conflictingPort);
            request.put("baiyunTransfer","none");
            result.put("island",island);
            result.put("hainan",rules.evaluate(code,request,false));
        }
        if (group(code) && guilin && days<=6 && !entry.isBefore(GUILIN_VERIFIED_FROM)) {
            result.put("guilinGroup",true);
        }
        boolean listed=!rules.countryRule(code,"transit").isEmpty();
        result.put("listed",listed);
        result.put("outside",outside);
        result.put("different",!origin.equals(next));
        result.put("onward",Boolean.TRUE.equals(input.get("onward")));
        if (listed) {
            Map<String,Object> rule=rules.countryRule(code,"transit");
            boolean valid=rules.available(rule,entry);
            int limit=((Number)rule.get("perEntryDays")).intValue();
            String in=String.valueOf(input.getOrDefault("entryPort","")).trim();
            String out=String.valueOf(input.getOrDefault("exitPort","")).trim();
            Map<String,String> ports=cities.transitReference(in,out,"");
            result.put("ports",ports);
            result.put("available",valid);
            result.put("duration",days<=limit);
            if (valid) result.put("transitEnd",entry.plusDays(limit).toString());
            boolean mismatch=!valid || days>limit || origin.equals(next) || !outside.isEmpty()
                    || ports.containsValue("unknown");
            result.put("transitStatus",mismatch?"review":validPassport && Boolean.TRUE.equals(input.get("onward"))
                    && "listed".equals(ports.get("entry")) && "listed".equals(ports.get("exit"))?"basic":"pending");
        }
        result.put("status","screened");
        result.put("verified",rules.verifiedAsOf("transit"));
        return result;
    }

    private boolean conflictsWithHainan(Object port) {
        if (port == null || port.toString().trim().isEmpty() || "other".equals(port)) return false;
        return !cities.cityPorts(cities.find("haikou"), "zh").contains(port)
                && !cities.cityPorts(cities.find("sanya"), "zh").contains(port);
    }

    private Map<String,Object> invalid() {return Collections.singletonMap("status","invalid");}
}
