package com.chinavisamap.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class CountryGuideService {

    public static final String TRANSIT_SOURCE = "https://www.nia.gov.cn/n741440/n741577/c1731205/content.html";

    private final List<Guide> guides;
    private final CountryCodeResolver resolver;
    private final PolicyRuleEngine engine;

    public CountryGuideService(ObjectMapper mapper, CountryCodeResolver resolver, PolicyRuleEngine engine) {
        this.resolver = resolver;
        this.engine = engine;
        this.guides = Collections.unmodifiableList(Arrays.asList(load(mapper, "japan"), load(mapper, "korea"), load(mapper, "thailand")));
    }

    public List<Guide> all() {
        return guides;
    }

    public Optional<Guide> find(String language, String country) {
        return guides.stream().filter(guide -> guide.getLanguage().equals(language) && guide.getCountry().equals(country)).findFirst();
    }

    public Optional<Guide> findByCountryPath(String path) {
        return guides.stream().filter(guide -> legacyPath(guide).equals(path)).findFirst();
    }

    public String legacyPath(Guide guide) {
        return "/country/" + resolver.routeCode(guide.getCountry());
    }

    public Map<String, Object> policy(Guide guide) {
        return engine.countryRule(guide.getCode(), guide.getPolicyType());
    }

    public Map<String, String> pageLabels(Guide guide) {
        Map<String, Object> policy = policy(guide);
        Map<String, String> values = new LinkedHashMap<>();
        guide.getLabels().forEach((key, value) -> values.put(key, replacePolicyValues(guide, policy, value)));
        return values;
    }

    public List<Faq> pageFaq(Guide guide) {
        Map<String, Object> policy = policy(guide);
        return guide.getFaq().stream().map(faq -> new Faq(replacePolicyValues(guide, policy, faq.getQuestion()),
                replacePolicyValues(guide, policy, faq.getAnswer()))).collect(Collectors.toList());
    }

    private String replacePolicyValues(Guide guide, Map<String, Object> policy, String value) {
        return value.replace("{days}", String.valueOf(policy.getOrDefault("perEntryDays", "")))
                .replace("{cap}", String.valueOf(policy.getOrDefault("cumulativeDays", "")))
                .replace("{window}", String.valueOf(policy.getOrDefault("cumulativeWindowDays", "")))
                .replace("{expiry}", formatDate(guide, String.valueOf(policy.getOrDefault("policyExpiry", ""))));
    }

    public String formatDate(Guide guide, String date) {
        if (date == null || date.isEmpty()) return "";
        String pattern;
        switch (guide.getLanguage()) {
            case "ja": pattern = "uuuu年M月d日"; break;
            case "ko": pattern = "uuuu년 M월 d일"; break;
            default: pattern = "d MMMM '(ค.ศ.)' uuuu";
        }
        return LocalDate.parse(date).format(DateTimeFormatter.ofPattern(pattern, Locale.forLanguageTag(guide.getLanguage())));
    }

    private Guide load(ObjectMapper mapper, String country) {
        try (InputStream stream = new ClassPathResource("country-guides/" + country + ".json").getInputStream()) {
            Guide guide = mapper.readValue(stream, Guide.class);
            if (!country.equals(guide.getCountry()) || !country.equals(resolver.policyKey(guide.getCode())) || policy(guide).isEmpty()) {
                throw new IllegalStateException("Country guide has no matching policy for " + country);
            }
            return guide;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load country guide for " + country, e);
        }
    }

    @Data
    public static class Guide {
        private String country;
        private String code;
        private String language;
        private String name;
        private String languageName;
        private String policyType;
        private String pageModified;
        private String visaUrl;
        private Map<String, String> labels;
        private Map<String, String> purposes;
        private Map<String, String> results;
        private List<Faq> faq;

        public String getPath() {
            return "/" + language + "/china-visa/" + country;
        }

        public boolean isBilateral() {
            return "mutual".equals(policyType);
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Faq {
        private String question;
        private String answer;
    }
}
