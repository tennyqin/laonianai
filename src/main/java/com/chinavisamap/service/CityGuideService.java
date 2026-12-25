package com.chinavisamap.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.*;

@Service
public class CityGuideService {
    public static class City {
        public String slug, name, nameZh, province, airports, budget, source, next, modified;
        public String phrase, phraseEn, interests;
        public Photo cover, scene;
        public int days;
        public Map<String, String> en, zh;
        public List<Stop> stops;
        public List<Place> waypoints;

        public String display(String lang) {
            return "zh".equals(lang) ? nameZh : name;
        }

        public Map<String, String> copy(String lang) {
            return "zh".equals(lang) ? zh : en;
        }

        public String searchTerms() {
            StringJoiner terms = new StringJoiner(" ");
            terms.add(slug).add(name).add(nameZh).add(airports);
            for (Stop stop : stops) terms.add(stop.name).add(stop.nameZh);
            for (Place waypoint : waypoints) terms.add(waypoint.name).add(waypoint.nameZh);
            return terms.add(en.get("theme")).add(zh.get("theme")).add(en.get("dish")).add(zh.get("dish")).toString();
        }
    }

    public static class Photo {
        public String author, source, en, zh;

        public String alt(String lang) {
            return "zh".equals(lang) ? zh : en;
        }

        private boolean valid() {
            return hasText(author, source, en, zh) && source.startsWith("https://");
        }
    }

    public static class Place {
        public String name, nameZh;
    }

    public static class Stop extends Place {
        public String en, zh, planEn, planZh;
    }

    private final Map<String, City> cities = new LinkedHashMap<>();
    private final List<Map<String, String>> ports;
    private final Map<String, Map<String, String>> provinces = new HashMap<>();

    public CityGuideService(ObjectMapper mapper) throws IOException {
        try (InputStream input = new ClassPathResource("static/ports-transit.json").getInputStream()) {
            ports = mapper.readValue(input, new TypeReference<List<Map<String, String>>>() {});
            for (Map<String, String> row : ports) provinces.put(row.get("provinceZh"), row);
        }
        try (InputStream input = new ClassPathResource("cities.json").getInputStream()) {
            for (City city : mapper.readValue(input, City[].class)) {
                LocalDate.parse(city.modified);
                if (!city.slug.matches("[a-z-]+") || cities.put(city.slug, city) != null
                        || !provinces.containsKey(city.province) || city.stops.isEmpty()
                        || !city.en.keySet().equals(city.zh.keySet()) || cityPorts(city, "en").isEmpty()
                        || !hasText(city.phrase, city.phraseEn, city.interests)
                        || city.waypoints == null || city.waypoints.isEmpty()
                        || city.waypoints.stream().anyMatch(p -> !hasText(p.name, p.nameZh))
                        || city.stops.stream().anyMatch(s -> !hasText(s.name, s.nameZh, s.en, s.zh, s.planEn, s.planZh))
                        || !validCopy(city.en) || !validCopy(city.zh) || !validPhotos(city)) {
                    throw new IllegalStateException("Invalid city data: " + city.slug);
                }
            }
        }
        for (City city : cities.values()) {
            if (!cities.containsKey(city.next)) throw new IllegalStateException("Unknown related city: " + city.next);
        }
    }

    private static boolean hasText(String... values) {
        return Arrays.stream(values).allMatch(StringUtils::hasText);
    }

    private static boolean validCopy(Map<String, String> copy) {
        return copy.keySet().containsAll(Arrays.asList("experienceTitle", "experience", "dish", "food",
                "stay", "visitorQuestion", "visitorAnswer", "seoTitle", "entryIntro")) && copy.values().stream().allMatch(StringUtils::hasText);
    }

    private static boolean validPhotos(City city) {
        if (city.cover == null || !city.cover.valid() || city.scene == null || !city.scene.valid()) return false;
        for (String suffix : Arrays.asList(".webp", "-card.webp", "-local.webp")) {
            if (!new ClassPathResource("static/cities/" + city.slug + suffix).exists()) return false;
        }
        return true;
    }

    public City find(String slug) { return cities.get(slug); }
    public Collection<City> all() { return Collections.unmodifiableCollection(cities.values()); }
    public List<Map<String, String>> transitPorts() { return ports; }

    private static final Map<String,String> AIRPORTS = new HashMap<>();
    static {
        AIRPORTS.put("北京首都","PEK");
        AIRPORTS.put("北京大兴","PKX");
        AIRPORTS.put("上海浦东","PVG");
        AIRPORTS.put("上海虹桥","SHA");
        AIRPORTS.put("重庆江北","CKG");
        AIRPORTS.put("成都天府","TFU");
        AIRPORTS.put("成都双流","CTU");
        AIRPORTS.put("杭州萧山","HGH");
        AIRPORTS.put("广州白云","CAN");
        AIRPORTS.put("深圳宝安","SZX");
        AIRPORTS.put("西安咸阳","XIY");
        AIRPORTS.put("张家界荷花","DYG");
        AIRPORTS.put("三亚凤凰","SYX");
        AIRPORTS.put("海口美兰","HAK");
    }

    public Map<String,String> portChoices(String lang) {
        Map<String,String> options = new LinkedHashMap<>();
        for (Map<String,String> row : ports) {
            String[] names = row.get("portsZh").split("、");
            String[] translations = row.get("portsEn").split(", ");
            if (names.length != translations.length) throw new IllegalStateException("Unpaired transit ports");
            for (int i=0; i<names.length; i++) {
                String airport = AIRPORTS.get(names[i].replace("国际机场口岸", ""));
                String label = "zh".equals(lang) ? names[i] : translations[i];
                options.put(names[i], airport == null ? label : airport + " · " + label);
            }
        }
        return options;
    }

    public Map<String,String> areaChoices(String lang) {
        Map<String,String> options = new LinkedHashMap<>();
        for (City city : all()) options.put(city.slug, city.display(lang));
        for (Map<String,String> row : ports) {
            if (!options.containsValue(row.get("zh".equals(lang) ? "provinceZh" : "provinceEn"))) {
                options.put(row.get("provinceZh"), row.get("zh".equals(lang) ? "provinceZh" : "provinceEn"));
            }
        }
        return options;
    }

    public Map<String,String> transitReference(String entry, String exit, String destination) {
        Map<String,String> checks = new LinkedHashMap<>();
        Map<String,String> names = portChoices("en");
        if (!entry.isEmpty()) checks.put("entry",names.containsKey(entry) ? "listed" : "unknown");
        if (!exit.isEmpty()) checks.put("exit",names.containsKey(exit) ? "listed" :
                "guangdong-other".equals(exit) ? "guangdong" : "unknown");
        City city = find(destination);
        Map<String,String> region = provinces.get(city == null ? destination : city.province);
        if (region != null) {
            checks.put("areaZh",region.get("areaZh"));
            checks.put("areaEn",region.get("areaEn"));
        } else if (!destination.isEmpty()) checks.put("area","unknown");
        return checks;
    }

    public String lastModified() {
        return cities.values().stream().map(c -> c.modified).max(String::compareTo).get();
    }

    public String area(City city, String lang) {
        return provinces.get(city.province).get("zh".equals(lang) ? "areaZh" : "areaEn");
    }

    // Match the Chinese port names, keeping their paired English labels in the published order.
    public List<String> cityPorts(City city, String lang) {
        Map<String, String> row = provinces.get(city.province);
        String[] names = row.get("portsZh").split("、");
        String[] translations = row.get("portsEn").split(", ");
        if (names.length != translations.length) throw new IllegalStateException("Unpaired ports: " + city.province);
        List<String> local = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            String port = names[i];
            if (port.startsWith(city.nameZh)
                    || ("guangzhou".equals(city.slug) && port.startsWith("南沙港"))
                    || ("shenzhen".equals(city.slug) && port.startsWith("蛇口港"))) {
                local.add("zh".equals(lang) ? port : translations[i]);
            }
        }
        return local;
    }
}
