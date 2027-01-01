package com.chinavisamap.service;

import com.chinavisamap.entity.CountryDetail;
import com.chinavisamap.entity.CountryPolicy;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class StructuredDataService {

    private static final String BASE_URL = "https://chinavisamap.com";

    private final ObjectMapper objectMapper;
    private final CountryCodeResolver countryCodeResolver;
    private final SiteMetadataService siteMetadataService;

    public StructuredDataService(ObjectMapper objectMapper,
                                 CountryCodeResolver countryCodeResolver,
                                 SiteMetadataService siteMetadataService) {
        this.objectMapper = objectMapper;
        this.countryCodeResolver = countryCodeResolver;
        this.siteMetadataService = siteMetadataService;
    }

    public String buildHome(String lang, String siteName, String title, String description) {
        return buildHome(lang, siteName, title, description, Collections.emptyList());
    }

    public String buildHome(String lang, String siteName, String title, String description,
                            List<Map<String, Object>> faqs) {
        Map<String, Object> graph = new LinkedHashMap<>();
        List<Map<String, Object>> items = new ArrayList<>();

        Map<String, Object> website = new LinkedHashMap<>();
        website.put("@type", "WebSite");
        website.put("@id", BASE_URL + "/#website");
        website.put("url", BASE_URL + "/?lang=" + lang);
        website.put("name", siteName);
        website.put("description", description);
        website.put("inLanguage", lang);
        Map<String, Object> searchAction = new LinkedHashMap<>();
        searchAction.put("@type", "SearchAction");
        searchAction.put("target", BASE_URL + "/?lang=" + lang + "&keyword={search_term_string}");
        searchAction.put("query-input", "required name=search_term_string");
        website.put("potentialAction", searchAction);
        items.add(website);

        Map<String, Object> organization = new LinkedHashMap<>();
        organization.put("@type", "Organization");
        organization.put("@id", BASE_URL + "/#organization");
        organization.put("name", siteName);
        organization.put("logo", BASE_URL + "/brand-512.png");
        organization.put("url", BASE_URL + "/?lang=" + lang);
        items.add(organization);

        Map<String, Object> webpage = new LinkedHashMap<>();
        webpage.put("@type", "WebPage");
        webpage.put("@id", BASE_URL + "/?lang=" + lang + "#webpage");
        webpage.put("url", BASE_URL + "/?lang=" + lang);
        webpage.put("name", title);
        webpage.put("description", description);
        webpage.put("inLanguage", lang);
        webpage.put("isPartOf", Collections.singletonMap("@id", BASE_URL + "/#website"));
        webpage.put("dateModified", siteMetadataService.pageLastModified("/"));
        items.add(webpage);

        // The FAQ block is visible on the homepage. Mirror those exact questions in
        // JSON-LD so crawlers receive the same 2027 policy answers as readers.
        if (faqs != null && !faqs.isEmpty()) {
            List<Map<String, Object>> questions = new ArrayList<>();
            for (Map<String, Object> faq : faqs) {
                if (faq == null) continue;
                boolean zh = "zh".equals(lang);
                String question = stringValue(faq.get(zh ? "qZh" : "q"));
                String answer = stringValue(faq.get(zh ? "aZh" : "a"));
                if (isBlank(question) || isBlank(answer)) continue;
                Map<String, Object> questionNode = new LinkedHashMap<>();
                questionNode.put("@type", "Question");
                questionNode.put("name", question);
                Map<String, Object> acceptedAnswer = new LinkedHashMap<>();
                acceptedAnswer.put("@type", "Answer");
                acceptedAnswer.put("text", answer);
                questionNode.put("acceptedAnswer", acceptedAnswer);
                questions.add(questionNode);
            }
            if (!questions.isEmpty()) {
                Map<String, Object> faqPage = new LinkedHashMap<>();
                faqPage.put("@type", "FAQPage");
                faqPage.put("@id", BASE_URL + "/?lang=" + lang + "#faq");
                faqPage.put("inLanguage", lang);
                faqPage.put("isPartOf", Collections.singletonMap("@id", BASE_URL + "/?lang=" + lang + "#webpage"));
                faqPage.put("mainEntity", questions);
                items.add(faqPage);
            }
        }

        graph.put("@context", "https://schema.org");
        graph.put("@graph", items);
        return toJson(graph);
    }

    public String buildCountry(CountryDetail detail, String lang, String canonicalUrl) {
        return buildCountry(detail, lang, canonicalUrl, null, Collections.emptyMap());
    }

    public String buildCountry(CountryDetail detail,
                               String lang,
                               String canonicalUrl,
                               CountryPolicy policy,
                               Map<String, Object> extra) {
        String name = "zh".equals(lang) ? detail.getNameZh() : detail.getName();
        String description = "zh".equals(lang) ? detail.getSeoDescZh() : detail.getSeoDesc();
        String title = "zh".equals(lang) ? detail.getSeoTitleZh() : detail.getSeoTitle();
        // Policy-detail SEO is resolved by CountryController after applying
        // country-intent / priority overrides. JSON-LD must use the same final
        // title and description as the HTML <title> and meta description.
        if (extra != null) {
            String resolvedTitle = stringValue(extra.get("zh".equals(lang) ? "policySeoTitleZh" : "policySeoTitleEn"));
            String resolvedDesc = stringValue(extra.get("zh".equals(lang) ? "policySeoDescZh" : "policySeoDescEn"));
            if (!isBlank(resolvedTitle)) title = resolvedTitle;
            if (!isBlank(resolvedDesc)) description = resolvedDesc;
        }
        if (isBlank(title)) {
            String verified = siteMetadataService.lastVerified();
            String policyYear = verified.length() >= 4 ? verified.substring(0, 4) : "2027";
            title = name + " China Visa-Free Policy " + policyYear;
        }
        if (isBlank(description)) description = name + " China visa-free policy, stay duration, requirements and entry information.";

        String canonicalRoute = canonicalCountryRoute(detail.getCode());
        List<Map<String, Object>> graph = new ArrayList<>();

        Map<String, Object> webpage = new LinkedHashMap<>();
        webpage.put("@type", "WebPage");
        webpage.put("@id", canonicalUrl + "#webpage");
        webpage.put("url", canonicalUrl);
        webpage.put("name", title);
        webpage.put("description", description);
        webpage.put("inLanguage", lang);
        webpage.put("dateModified", siteMetadataService.pageLastModified("/country/" + canonicalRoute + "/" + detail.getPolicyType()));
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("@type", "Country");
        about.put("name", name);
        webpage.put("about", about);
        graph.add(webpage);

        Map<String, Object> breadcrumb = new LinkedHashMap<>();
        breadcrumb.put("@type", "BreadcrumbList");
        List<Map<String, Object>> elements = new ArrayList<>();
        elements.add(breadcrumbItem(1, "zh".equals(lang) ? "首页" : "Home", BASE_URL + "/?lang=" + lang));
        elements.add(breadcrumbItem(2, name, BASE_URL + "/country/" + canonicalRoute + "?lang=" + lang));
        elements.add(breadcrumbItem(3, title, canonicalUrl));
        breadcrumb.put("itemListElement", elements);
        graph.add(breadcrumb);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("@context", "https://schema.org");
        result.put("@graph", graph);
        return toJson(result);
    }

    public String buildCountryHome(CountryDetail detail,
                                   String lang,
                                   String canonicalUrl,
                                   Map<String, Object> extra,
                                   List<String> types,
                                   Map<String, CountryDetail> policyDetails) {
        String name = "zh".equals(lang) ? detail.getNameZh() : detail.getName();
        if (extra == null) extra = Collections.emptyMap();
        if (policyDetails == null) policyDetails = Collections.emptyMap();
        String title = "zh".equals(lang) ? stringValue(extra.get("homeSeoTitleZh")) : stringValue(extra.get("homeSeoTitleEn"));
        String description = "zh".equals(lang) ? stringValue(extra.get("homeSeoDescZh")) : stringValue(extra.get("homeSeoDescEn"));
        if (isBlank(title)) title = name + ("zh".equals(lang) ? "来华签证政策" : " travel to China visa-free guide");
        if (isBlank(description)) description = "zh".equals(lang) ? name + "公民来华免签政策、停留期限、入境条件与常见问题。" : name + " citizens traveling to China: visa-free policies, stay duration, entry rules and FAQs.";

        String canonicalRoute = canonicalCountryRoute(detail.getCode());
        List<Map<String, Object>> graph = new ArrayList<>();
        Map<String, Object> page = new LinkedHashMap<>();
        page.put("@type", "WebPage");
        page.put("@id", canonicalUrl + "#webpage");
        page.put("url", canonicalUrl);
        page.put("name", title);
        page.put("description", description);
        page.put("inLanguage", lang);
        page.put("dateModified", siteMetadataService.pageLastModified("/country/" + canonicalRoute));
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("@type", "Country");
        about.put("name", name);
        page.put("about", about);
        graph.add(page);

        Map<String, Object> breadcrumb = new LinkedHashMap<>();
        breadcrumb.put("@type", "BreadcrumbList");
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(breadcrumbItem(1, "zh".equals(lang) ? "首页" : "Home", BASE_URL + "/?lang=" + lang));
        items.add(breadcrumbItem(2, name, canonicalUrl));
        breadcrumb.put("itemListElement", items);
        graph.add(breadcrumb);

        Map<String, Object> itemList = new LinkedHashMap<>();
        itemList.put("@type", "ItemList");
        List<Map<String, Object>> listItems = new ArrayList<>();
        int pos = 1;
        for (String type : types) {
            CountryDetail pd = policyDetails.get(type);
            if (pd == null) continue;
            String label = "zh".equals(lang) ? pd.getPolicyTypeZh() : pd.getPolicyType();
            Map<String, Object> li = new LinkedHashMap<>();
            li.put("@type", "ListItem");
            li.put("position", pos++);
            li.put("name", label);
            li.put("url", BASE_URL + "/country/" + canonicalRoute + "/" + type + "?lang=" + lang);
            listItems.add(li);
        }
        itemList.put("itemListElement", listItems);
        graph.add(itemList);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("@context", "https://schema.org");
        result.put("@graph", graph);
        return toJson(result);
    }

    public String buildArticle(Map<String, Object> article, String lang, String canonicalUrl) {
        String title = "zh".equals(lang) ? stringValue(article.get("titleZh")) : stringValue(article.get("titleEn"));
        String description = "zh".equals(lang) ? stringValue(article.get("summaryZh")) : stringValue(article.get("summaryEn"));
        String publishAt = stringValue(article.get("publishAt"));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("@context", "https://schema.org");
        data.put("@type", "Article");
        data.put("headline", title);
        data.put("description", description);
        data.put("url", canonicalUrl);
        data.put("inLanguage", lang);
        if (!isBlank(publishAt)) data.put("datePublished", publishAt);
        String dateModified = stringValue(article.get("dateModified"));
        if (!isBlank(dateModified)) data.put("dateModified", dateModified);
        if ("city-transport".equals(article.get("categoryId")) && article.get("citySlugs") instanceof List) {
            List<?> slugs = (List<?>)article.get("citySlugs");
            if (!slugs.isEmpty()) data.put("image", BASE_URL + "/cities/" + slugs.get(0) + ".webp");
        }
        if (!data.containsKey("image")) {
            // Most guides do not have a city cover. Keep Article.image complete with
            // the existing share artwork instead of omitting the recommended field.
            data.put("image", BASE_URL + "/share-cover.jpg");
        }
        String category = stringValue(article.get("zh".equals(lang) ? "categoryZh" : "categoryEn"));
        if (!isBlank(category)) data.put("articleSection", category);
        Object tags = article.get("zh".equals(lang) ? "tagsZh" : "tagsEn");
        if (tags instanceof List && !((List<?>) tags).isEmpty()) data.put("keywords", tags);
        Map<String, Object> author = new LinkedHashMap<>();
        author.put("@type", "Organization");
        author.put("name", "ChinaVisaMap");
        author.put("url", BASE_URL);
        data.put("author", author);
        Map<String, Object> publisher = new LinkedHashMap<>();
        publisher.put("@type", "Organization");
        publisher.put("name", "ChinaVisaMap");
        publisher.put("url", BASE_URL);
        Map<String, Object> logo = new LinkedHashMap<>();
        logo.put("@type", "ImageObject");
        logo.put("url", BASE_URL + "/brand-512.png");
        logo.put("width", 512);
        logo.put("height", 512);
        publisher.put("logo", logo);
        data.put("publisher", publisher);
        Map<String, Object> mainEntity = new LinkedHashMap<>();
        mainEntity.put("@type", "WebPage");
        mainEntity.put("@id", canonicalUrl);
        data.put("mainEntityOfPage", mainEntity);

        Map<String, Object> breadcrumb = new LinkedHashMap<>();
        breadcrumb.put("@type", "BreadcrumbList");
        List<Map<String, Object>> trail = new ArrayList<>();
        boolean zh = "zh".equals(lang);
        trail.add(breadcrumbItem(1, zh ? "首页" : "Home", BASE_URL + "/?lang=" + lang));
        trail.add(breadcrumbItem(2, zh ? "旅行指南" : "Travel guides", BASE_URL + "/articles?lang=" + lang));
        trail.add(breadcrumbItem(3, title, canonicalUrl));
        breadcrumb.put("itemListElement", trail);

        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("@context", "https://schema.org");
        graph.put("@graph", Arrays.asList(data, breadcrumb));
        return toJson(graph);
    }

    /**
     * Minimal page schema for the Japanese, Korean and Thai country guides.
     * They use a separate template and previously had no structured data.
     */
    public String buildCountryGuide(String lang, String title, String description,
                                    String canonicalUrl, String modified) {
        Map<String, Object> page = new LinkedHashMap<>();
        page.put("@type", "WebPage");
        page.put("@id", canonicalUrl);
        page.put("url", canonicalUrl);
        page.put("name", title);
        page.put("description", description);
        page.put("inLanguage", lang);
        if (!isBlank(modified)) page.put("dateModified", modified);

        Map<String, Object> breadcrumb = new LinkedHashMap<>();
        breadcrumb.put("@type", "BreadcrumbList");
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(breadcrumbItem(1, "ChinaVisaMap", BASE_URL + "/"));
        items.add(breadcrumbItem(2, title, canonicalUrl));
        breadcrumb.put("itemListElement", items);

        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("@context", "https://schema.org");
        graph.put("@graph", Arrays.asList(page, breadcrumb));
        return toJson(graph);
    }

    public String buildVisaGuide(String lang, String title, String description, String canonicalUrl) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("@context", "https://schema.org");
        data.put("@type", "WebPage");
        data.put("@id", canonicalUrl + "#webpage");
        data.put("url", canonicalUrl);
        data.put("name", title);
        data.put("description", description);
        data.put("inLanguage", lang);
        Map<String, Object> breadcrumb = new LinkedHashMap<>();
        breadcrumb.put("@type", "BreadcrumbList");
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(breadcrumbItem(1, "zh".equals(lang) ? "首页" : "Home", BASE_URL + "/?lang=" + lang));
        items.add(breadcrumbItem(2, title, canonicalUrl));
        breadcrumb.put("itemListElement", items);
        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("@context", "https://schema.org");
        graph.put("@graph", Arrays.asList(data, breadcrumb));
        return toJson(graph);
    }

    private String canonicalCountryRoute(String code) {
        return countryCodeResolver.routeCode(countryCodeResolver.policyKey(code));
    }

    private Map<String, Object> breadcrumbItem(int position, String name, String url) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("@type", "ListItem");
        item.put("position", position);
        item.put("name", name);
        item.put("item", url);
        return item;
    }

    private String toJson(Object object) {
        try {
            return objectMapper.writeValueAsString(object);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to generate structured data", e);
        }
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
