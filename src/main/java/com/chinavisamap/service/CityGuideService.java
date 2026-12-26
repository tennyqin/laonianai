package com.chinavisamap.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class CityGuideService {
    private static final DateTimeFormatter ENGLISH_DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter CHINESE_DATE = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINESE);
    public static class City {
        public String slug, name, nameZh, province, airports, budget, source, next, modified;
        public String phrase, phraseEn, interests;
        public Photo cover, scene;
        public List<Photo> gallery;
        public String tone, taxi;
        public double lon, lat;
        public int labelX, labelY, priceTier;

        public boolean hainan() { return "海南".equals(province); }
        public int x() { return (int)Math.round((lon - 96) * 20); }
        public int y() { return (int)Math.round((49 - lat) * 24); }
        public String hotel(int level) {
            String[][] ranges = {{"120–240","260–500","650+"},{"160–320","350–680","850+"},{"220–400","480–900","1100+"}};
            return ranges[priceTier][level];
        }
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

        public String modifiedDisplay(String lang) {
            try {
                LocalDate date = LocalDate.parse(modified);
                return date.format("zh".equals(lang) ? CHINESE_DATE : ENGLISH_DATE);
            } catch (RuntimeException ignored) {
                return modified;
            }
        }

        public String searchTerms() {
            StringJoiner terms = new StringJoiner(" ");
            terms.add(slug).add(name).add(nameZh).add(airports);
            for (Stop stop : stops) terms.add(stop.name).add(stop.nameZh);
            for (Place waypoint : waypoints) terms.add(waypoint.name).add(waypoint.nameZh);
            return terms.add(en.get("theme")).add(zh.get("theme")).add(en.get("dish")).add(zh.get("dish")).toString();
        }
    }

    public static class Route {
        public String slug, days;
        public List<String> stops, articles;
        public Map<String,String> en, zh;
        public Map<String,String> copy(String lang) { return "zh".equals(lang) ? zh : en; }
        public String title(String lang) { return copy(lang).get("title"); }
    }
    private final Map<String,Route> routes = new LinkedHashMap<>();
    public Collection<Route> routes() { return Collections.unmodifiableCollection(routes.values()); }
    public Route route(String slug) { return routes.get(slug); }

    public List<Route> routesForArticle(String article) {
        List<Route> related = new ArrayList<>();
        for (Route route : routes.values()) {
            if (route.articles.contains(article)) related.add(route);
        }
        return related;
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
                        || !city.en.keySet().equals(city.zh.keySet()) || (cityPorts(city, "en").isEmpty() && !"suzhou".equals(city.slug))
                        || !city.tone.matches("#[0-9a-f]{6}") || city.priceTier < 0 || city.priceTier > 2
                        || city.x()<0 || city.x()>800 || city.y()<0 || city.y()>816
                        || !hasText(city.phrase, city.phraseEn, city.interests)
                        || city.waypoints == null || city.waypoints.isEmpty()
                        || city.waypoints.stream().anyMatch(p -> !hasText(p.name, p.nameZh))
                        || city.stops.stream().anyMatch(s -> !hasText(s.name, s.nameZh, s.en, s.zh, s.planEn, s.planZh))
                        || !validCopy(city.en) || !validCopy(city.zh) || !validPhotos(city)) {
                    throw new IllegalStateException("Invalid city data: " + city.slug);
                }
            }
        }
        try (InputStream input = new ClassPathResource("city-routes.json").getInputStream()) {
            for (Route route : mapper.readValue(input, Route[].class)) {
                if (!route.slug.matches("[a-z-]+") || routes.put(route.slug,route)!=null ||
                        route.articles == null || route.stops.size()<2 || !cities.keySet().containsAll(route.stops) ||
                        !route.en.keySet().equals(route.zh.keySet()) || !route.en.keySet().containsAll(route.stops) ||
                        !route.en.keySet().containsAll(Arrays.asList("title","question","answer","transport"))) {
                    throw new IllegalStateException("Invalid itinerary " + route.slug);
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
                "stay", "visitorQuestion", "visitorAnswer", "seoTitle", "entryIntro", "transfer", "booking", "diet", "pitfall",
                "shortConnection", "longConnection", "dayFour", "dayFive")) && copy.values().stream().allMatch(StringUtils::hasText);
    }

    private static boolean validPhotos(City city) {
        if (city.cover == null || !city.cover.valid() || city.scene == null || !city.scene.valid()) return false;
        if (city.gallery == null || city.gallery.size()!=2 || !city.gallery.stream().allMatch(Photo::valid)) return false;
        for (String suffix : Arrays.asList(".webp", "-card.webp", "-local.webp", "-view1.webp", "-view2.webp")) {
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
        AIRPORTS.put("哈尔滨太平","HRB");
        AIRPORTS.put("长沙黄花","CSX");
        AIRPORTS.put("昆明长水","KMG");
        AIRPORTS.put("桂林两江","KWL");
        AIRPORTS.put("苏南硕放","WUX");
        AIRPORTS.put("天津滨海","TSN");
        AIRPORTS.put("石家庄正定","SJW");
        AIRPORTS.put("沈阳桃仙","SHE");
        AIRPORTS.put("大连周水子","DLC");
        AIRPORTS.put("南京禄口","NKG");
        AIRPORTS.put("扬州泰州","YTY");
        AIRPORTS.put("宁波栎社","NGB");
        AIRPORTS.put("温州龙湾","WNZ");
        AIRPORTS.put("义乌","YIW");
        AIRPORTS.put("合肥新桥","HFE");
        AIRPORTS.put("黄山屯溪","TXN");
        AIRPORTS.put("福州长乐","FOC");
        AIRPORTS.put("厦门高崎","XMN");
        AIRPORTS.put("泉州晋江","JJN");
        AIRPORTS.put("武夷山","WUS");
        AIRPORTS.put("济南遥墙","TNA");
        AIRPORTS.put("青岛胶东","TAO");
        AIRPORTS.put("烟台蓬莱","YNT");
        AIRPORTS.put("威海大水泊","WEH");
        AIRPORTS.put("郑州新郑","CGO");
        AIRPORTS.put("武汉天河","WUH");
        AIRPORTS.put("揭阳潮汕","SWA");
        AIRPORTS.put("贵阳龙洞堡","KWE");
        AIRPORTS.put("太原武宿","TYN");
        AIRPORTS.put("南昌昌北","KHN");
        AIRPORTS.put("南宁吴圩","NNG");
        AIRPORTS.put("北海福成","BHY");
        AIRPORTS.put("丽江三义","LJG");
    }

    public Map<String,String> portChoices(String lang) {
        Map<String,String> options = new LinkedHashMap<>();
        for (Map<String,String> row : ports) {
            String[] names = row.get("portsZh").split("、");
            String[] translations = row.get("portsEn").split(", ");
            if (names.length != translations.length) throw new IllegalStateException("Unpaired transit ports");
            for (int i=0; i<names.length; i++) {
                String airport = AIRPORTS.get(names[i].replaceFirst("(国际)?机场口岸$", ""));
                String label = "zh".equals(lang) ? names[i] : translations[i];
                options.put(names[i], airport == null ? label : airport + " · " + label);
            }
        }
        return options;
    }

    public List<City> guidesIn(String province) {
        List<City> result = new ArrayList<>();
        for (City city : all()) if (province.equals(city.province)) result.add(city);
        return result;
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
