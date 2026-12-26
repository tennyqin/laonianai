package com.chinavisamap.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.chinavisamap.service.SeoService;
import com.chinavisamap.service.CityGuideService;
import com.chinavisamap.service.CityGuideService.City;
import com.chinavisamap.service.StructuredDataService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Controller
public class ArticleController {

    private List<Map<String, Object>> articleList;
    private final CityGuideService cities;
    private final SeoService seoService;
    private final StructuredDataService structuredDataService;

    public static final List<Map<String, String>> ALL_CATEGORIES;

    static {
        List<Map<String, String>> temp = new ArrayList<>();
        temp.add(category("visa-free-tips", "Visa-Free Tips", "免签政策提示"));
        temp.add(category("china-life-apps", "China Life & Apps", "中国生活与APP"));
        temp.add(category("travel-customs", "Travel Customs", "旅行风俗文化"));
        temp.add(category("border-inspection-pitfalls", "Border-Inspection Pitfalls", "边检出入境踩坑"));
        temp.add(category("country-visa-guides", "Country Visa Guides", "国家签证指南"));
        temp.add(category("city-transport", "City Transport", "城市交通"));
        ALL_CATEGORIES = Collections.unmodifiableList(temp);
    }

    private static Map<String, String> category(String id, String en, String zh) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("en", en);
        result.put("zh", zh);
        return result;
    }

    private static Map<String, String> findCategory(String value) {
        String key = categoryKey(value);
        if (key.isEmpty()) return null;
        for (Map<String, String> category : ALL_CATEGORIES) {
            for (String alias : category.values()) {
                if (key.equals(categoryKey(alias))) return category;
            }
        }
        return null;
    }

    private static String categoryKey(String value) {
        return StringUtils.deleteWhitespace(StringUtils.defaultString(value)).toLowerCase(Locale.ROOT);
    }

    public ArticleController(ObjectMapper objectMapper, CityGuideService cities,
                             SeoService seoService,
                             StructuredDataService structuredDataService) {
        this.cities = cities;
        this.seoService = seoService;
        this.structuredDataService = structuredDataService;
        loadArticles(objectMapper);
    }

    private void loadArticles(ObjectMapper objectMapper) {
        try {
            JsonNode root = objectMapper.readTree(
                    new ClassPathResource("articles.json").getInputStream());

            if (root.isArray()) {
                articleList = objectMapper.convertValue(
                        root, new TypeReference<List<Map<String, Object>>>() {});
            } else if (root.isObject() && root.has("content")) {
                JsonNode content = root.get("content");
                if (content.isTextual()) {
                    articleList = objectMapper.readValue(
                            content.asText(), new TypeReference<List<Map<String, Object>>>() {});
                } else {
                    articleList = objectMapper.convertValue(
                            content, new TypeReference<List<Map<String, Object>>>() {});
                }
            } else {
                articleList = Collections.emptyList();
            }

            DateTimeFormatter isoFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
            DateTimeFormatter displayFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
            DateTimeFormatter displayFormatterEn = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);
            DateTimeFormatter displayFormatterZh = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINESE);

            for (Map<String, Object> art : articleList) {
                Map<String, String> articleCategory = findCategory(text(art, "categoryEn"));
                if (articleCategory == null) articleCategory = findCategory(text(art, "categoryZh"));
                art.put("categoryId", articleCategory == null ? "" : articleCategory.get("id"));
                String en = text(art, "contentEn").replaceAll("<[^>]+>", " ").trim();
                String zh = text(art, "contentZh").replaceAll("<[^>]+>|\\s+", "");
                art.put("minutesEn", Math.max(1,(en.split("\\s+").length + 189) / 190));
                art.put("minutesZh", Math.max(1,(zh.length() + 299) / 300));
                for (String slug : destinations(art)) {
                    if (cities.find(slug) == null) throw new IllegalStateException("Unknown article city: " + slug);
                }
                String publishAtRaw = text(art, "publishAt");
                if (StringUtils.isNotBlank(publishAtRaw)) {
                    try {
                        LocalDateTime dt = LocalDateTime.parse(publishAtRaw, isoFormatter);
                        putDisplayDates(art, "displayPublishDate", dt, displayFormatter, displayFormatterEn, displayFormatterZh);
                    } catch (Exception ignored) {
                        putRawDisplayDates(art, "displayPublishDate", publishAtRaw);
                    }
                } else {
                    putRawDisplayDates(art, "displayPublishDate", "");
                }
                String modifiedRaw = text(art, "dateModified");
                if (StringUtils.isNotBlank(modifiedRaw)) {
                    try {
                        LocalDateTime md = LocalDateTime.parse(modifiedRaw.length() == 10 ? modifiedRaw + "T00:00:00" : modifiedRaw, isoFormatter);
                        putDisplayDates(art, "displayModifiedDate", md, displayFormatter, displayFormatterEn, displayFormatterZh);
                    } catch (Exception ignored) {
                        putRawDisplayDates(art, "displayModifiedDate", modifiedRaw);
                    }
                } else {
                    putRawDisplayDates(art, "displayModifiedDate", "");
                }
            }

            articleList.sort((a, b) ->
                    text(b, "publishAt").compareTo(text(a, "publishAt")));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load required articles.json", e);
        }
    }

    private void putDisplayDates(Map<String, Object> article, String prefix, LocalDateTime value,
                                 DateTimeFormatter legacy, DateTimeFormatter english, DateTimeFormatter chinese) {
        article.put(prefix, value.format(legacy));
        article.put(prefix + "En", value.format(english));
        article.put(prefix + "Zh", value.format(chinese));
    }

    private void putRawDisplayDates(Map<String, Object> article, String prefix, String value) {
        article.put(prefix, value);
        article.put(prefix + "En", value);
        article.put(prefix + "Zh", value);
    }

    @GetMapping("/articles")
    public String articleList(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String city,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size,
            @RequestParam(defaultValue = "en") String lang,
            Model model
    ) {
        final String currentLang = seoService.normalizeLang(lang);
        final int currentPage = page == null ? 1 : Math.max(page, 1);
        final int currentSize = size == null ? 10 : Math.min(Math.max(size, 1), 50);
        final Map<String, String> selectedCategory = findCategory(category);
        final String currentCategory = StringUtils.isBlank(category) ? null
                : selectedCategory == null ? category.trim() : selectedCategory.get("id");

        String destination = StringUtils.trimToNull(city);
        String search = StringUtils.trimToNull(keyword);
        boolean filtered = search != null || currentCategory != null || destination != null;
        List<City> matches = cities.all().stream()
                .filter(c -> destination == null ? matchesCity(c, normalize(search)) : c.slug.equals(destination))
                .collect(Collectors.toList());
        Set<String> slugs = matches.stream().map(c -> c.slug).collect(Collectors.toSet());
        model.addAttribute("cityFilter", destination);
        model.addAttribute("guideCities", cities.all());
        model.addAttribute("foundCities", matches);
        model.addAttribute("foundRoutes", cities.routes().stream()
                .filter(route -> !Collections.disjoint(route.stops, slugs)).limit(3).collect(Collectors.toList()));
        model.addAttribute("filtered", filtered);
        model.addAttribute("featured", !filtered && currentPage == 1);
        model.addAttribute("cityDirectory", cities.all().stream().collect(Collectors.toMap(c -> c.slug, c -> c)));
        List<Map<String, Object>> source = new ArrayList<>(articleList);

        if (StringUtils.isNotBlank(category)) {
            source = source.stream()
                    .filter(art -> selectedCategory != null
                            && selectedCategory.get("id").equals(text(art, "categoryId")))
                    .collect(Collectors.toList());
        }

        if (destination != null) source.removeIf(art -> !destinations(art).contains(destination));

        if (search != null) {
            final String kw = normalize(search);
            boolean airportQuery = destination == null && !matches.isEmpty() && kw.matches("[a-z]{3}");
            Set<String> keywordCities = destination == null ? slugs : Collections.emptySet();
            source = source.stream()
                    .filter(art -> !kw.isEmpty() && ((destination == null && !Collections.disjoint(destinations(art), slugs)) || (!airportQuery && articleMatches(art, kw))))
                    .sorted((a, b) -> {
                        int byScore = Integer.compare(
                                articleScore(b, kw, currentLang, keywordCities),
                                articleScore(a, kw, currentLang, keywordCities));
                        if (byScore != 0) {
                            return byScore;
                        }
                        return text(a, currentLang.equals("zh") ? "titleZh" : "titleEn")
                                .compareToIgnoreCase(text(b, currentLang.equals("zh") ? "titleZh" : "titleEn"));
                    })
                    .collect(Collectors.toList());
        }

        int total = source.size();
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / currentSize);
        // Real pagination contains different articles, so it is not a duplicate
        // of page one. Search/filter variants and empty pages remain noindex.
        boolean standardPage = !filtered && currentSize == 10 && currentPage <= Math.max(1, totalPages);
        int canonicalPage = standardPage ? currentPage : 1;
        model.addAttribute("noIndex", !standardPage);
        model.addAttribute("canonicalUrl", seoService.articleListCanonical(currentLang, canonicalPage));
        model.addAttribute("hreflang", seoService.articleListHreflang(canonicalPage));

        // Pagination is a list resource, not an article resource. Any page number
        // beyond the available range must still render /articles with an empty list
        // state instead of being converted into a 404. Use long arithmetic so even
        // very large user-supplied page values cannot overflow the offset.
        long offset = ((long) currentPage - 1L) * currentSize;

        List<Map<String, Object>> pageData;
        if (offset >= total) {
            pageData = Collections.emptyList();
        } else {
            int start = (int) offset;
            int end = Math.min(start + currentSize, total);
            pageData = source.subList(start, end);
        }

        model.addAttribute("outOfRangePage", total > 0 && currentPage > totalPages);

        model.addAttribute("lang", currentLang);
        model.addAttribute("keyword", search);
        model.addAttribute("rangeStart", pageData.isEmpty() ? 0 : offset + 1);
        model.addAttribute("rangeEnd", pageData.isEmpty() ? 0 : offset + pageData.size());
        List<Integer> pageNumbers = java.util.stream.IntStream.rangeClosed(1, totalPages)
                .filter(i -> i == 1 || i == totalPages || Math.abs(i - currentPage) <= 2)
                .boxed().collect(Collectors.toList());
        List<Map<String, Object>> pagerItems = new ArrayList<>();
        Integer previous = null;
        for (Integer pageNumber : pageNumbers) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("number", pageNumber);
            item.put("url", articlePageUrl(currentLang, search, currentCategory, destination, pageNumber, currentSize));
            item.put("current", pageNumber == currentPage);
            item.put("gapBefore", previous != null && pageNumber > previous + 1);
            pagerItems.add(item);
            previous = pageNumber;
        }
        model.addAttribute("pagerItems", pagerItems);
        model.addAttribute("prevPageUrl", currentPage > 1
                ? articlePageUrl(currentLang, search, currentCategory, destination, currentPage - 1, currentSize) : null);
        model.addAttribute("nextPageUrl", currentPage < totalPages
                ? articlePageUrl(currentLang, search, currentCategory, destination, currentPage + 1, currentSize) : null);
        model.addAttribute("category", currentCategory);
        model.addAttribute("categoryLabel", selectedCategory == null ? currentCategory
                : selectedCategory.get(currentLang.equals("zh") ? "zh" : "en"));
        model.addAttribute("allCategories", ALL_CATEGORIES);
        model.addAttribute("page", currentPage);
        model.addAttribute("size", currentSize);
        model.addAttribute("total", total);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("articlePageList", pageData);
        return "articles-list";
    }

    private String articlePageUrl(String lang, String keyword, String category, String city, int page, int size) {
        StringBuilder url = new StringBuilder("/articles?lang=").append(UriUtils.encodeQueryParam(lang, StandardCharsets.UTF_8));
        if (StringUtils.isNotBlank(keyword)) url.append("&keyword=").append(UriUtils.encodeQueryParam(keyword, StandardCharsets.UTF_8));
        if (StringUtils.isNotBlank(category)) url.append("&category=").append(UriUtils.encodeQueryParam(category, StandardCharsets.UTF_8));
        if (StringUtils.isNotBlank(city)) url.append("&city=").append(UriUtils.encodeQueryParam(city, StandardCharsets.UTF_8));
        if (page > 1) url.append("&page=").append(page);
        if (size != 10) url.append("&size=").append(size);
        return url.append("#guides").toString();
    }

    @SuppressWarnings("unchecked")
    private List<String> destinations(Map<String,Object> article) {
        return (List<String>)article.getOrDefault("citySlugs", Collections.emptyList());
    }

    // Exact airport codes avoid "CAN" or "SHA" becoming broad substring matches.
    private boolean matchesCity(City city, String query) {
        if (query.isEmpty()) return false;
        String name = normalize(city.name);
        if (name.equals(query) || city.slug.equals(query) || city.nameZh.equals(query)) return true;
        if (Arrays.asList(city.airports.toLowerCase(Locale.ROOT).split("\\s*·\\s*")).contains(query)) return true;
        return city.waypoints.stream().anyMatch(p -> normalize(p.name).equals(query) || p.nameZh.equals(query));
    }

    private boolean articleMatches(Map<String, Object> art, String kw) {
        if (StringUtils.isBlank(kw)) {
            return true;
        }
        return normalize(art.get("titleEn")).contains(kw)
                || normalize(art.get("titleZh")).contains(kw)
                || normalize(art.get("contentEn")).contains(kw)
                || normalize(art.get("contentZh")).contains(kw);
    }

    /**
     * Title is intentionally weighted much higher than body content.
     * This improves usability without introducing metadata-only matches.
     */
    private int articleScore(Map<String, Object> art, String kw, String lang, Set<String> matches) {
        String title = normalize(art.get("zh".equals(lang) ? "titleZh" : "titleEn"));
        String otherTitle = normalize(art.get("zh".equals(lang) ? "titleEn" : "titleZh"));
        String content = normalize(art.get("zh".equals(lang) ? "contentZh" : "contentEn"));
        String otherContent = normalize(art.get("zh".equals(lang) ? "contentEn" : "contentZh"));

        int score = Collections.disjoint(destinations(art), matches) ? 0 :
                "city-transport".equals(art.get("categoryId")) ? 16000 : 3000;
        score += titleScore(title, kw, 10000);
        score += titleScore(otherTitle, kw, 6000);
        score += contentScore(content, kw, 1000);
        score += contentScore(otherContent, kw, 500);
        return score;
    }

    private int titleScore(String value, String kw, int base) {
        if (value.equals(kw)) return base + 1000;
        if (value.startsWith(kw)) return base + 500;
        if (value.contains(kw)) return base;
        return 0;
    }

    private int contentScore(String value, String kw, int base) {
        if (!value.contains(kw)) return 0;
        int occurrences = 0;
        int from = 0;
        while ((from = value.indexOf(kw, from)) >= 0 && occurrences < 10) {
            occurrences++;
            from += Math.max(kw.length(), 1);
        }
        return base + occurrences * 20;
    }

    private String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private String normalize(Object value) {
        if (value == null) return "";
        return String.valueOf(value)
                .replaceAll("<[^>]+>", " ")
                .replaceAll("['’‘]", "")
                .replaceAll("[\\p{Pd}\\s]+", " ")
                .trim().toLowerCase(Locale.ROOT);
    }

    @GetMapping("/articles/{id}")
    public String articleDetail(
            @PathVariable String id,
            @RequestParam(defaultValue = "en") String lang,
            Model model
    ) {
        final String currentLang = seoService.normalizeLang(lang);
        String articlePath = "/articles/" + id;

        Optional<Map<String, Object>> opt = articleList.stream()
                .filter(a -> id.equals(a.get("id")))
                .findFirst();

        if (!opt.isPresent()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Article not found");
        }

        model.addAttribute("canonicalUrl", seoService.canonical(articlePath, currentLang));
        model.addAttribute("hreflang", seoService.hreflang(articlePath));

        Map<String, Object> article = opt.get();
        model.addAttribute("lang", currentLang);
        model.addAttribute("article", article);
        List<City> nearby = destinations(article).stream().map(cities::find).limit(3).collect(Collectors.toList());
        model.addAttribute("articleCities", nearby);
        if (!nearby.isEmpty() && "city-transport".equals(article.get("categoryId"))) {
            City cover = nearby.get(0);
            model.addAttribute("coverCity", cover);
            model.addAttribute("imageUrl", seoService.baseUrl()+"/cities/"+cover.slug+".webp");
            model.addAttribute("imageAlt", cover.cover.alt(currentLang));
        }
        // Tool intent is editorial data, independent from visa eligibility rules.
        Object tool = article.get("toolIntent");
        model.addAttribute("articleToolIntent", tool == null ? "country" : String.valueOf(tool));
        model.addAttribute("structuredData", structuredDataService.buildArticle(
                article,
                currentLang,
                seoService.canonical(articlePath, currentLang)));
        return "articles-detail";
    }

    @GetMapping("/api/articles/random")
    @ResponseBody
    public List<Map<String, Object>> randomArticles(
            @RequestParam(defaultValue = "5") Integer limit) {
        int safeLimit = limit == null ? 5 : Math.min(Math.max(limit, 1), 20);
        List<Map<String, Object>> copy = new ArrayList<>(articleList);
        Collections.shuffle(copy);
        return copy.stream().limit(safeLimit).collect(Collectors.toList());
    }
}
