package com.chinavisamap.controller;

import com.chinavisamap.service.CountryGuideCheckService;
import com.chinavisamap.service.CountryGuideService;
import com.chinavisamap.service.CountryGuideService.Guide;
import com.chinavisamap.service.PolicyRuleEngine;
import com.chinavisamap.service.SeoService;
import com.chinavisamap.service.StructuredDataService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.server.ResponseStatusException;

import java.text.Collator;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

@Controller
public class CountryGuideController {

    private final CountryGuideService guides;
    private final CountryGuideCheckService checks;
    private final PolicyRuleEngine engine;
    private final SeoService seo;
    private final StructuredDataService structuredData;

    public CountryGuideController(CountryGuideService guides, CountryGuideCheckService checks, PolicyRuleEngine engine,
                                  SeoService seo, StructuredDataService structuredData) {
        this.guides = guides;
        this.checks = checks;
        this.engine = engine;
        this.seo = seo;
        this.structuredData = structuredData;
    }

    @GetMapping("/{language:ja|ko|th}/china-visa/{country}")
    public String page(@PathVariable String language, @PathVariable String country, Model model) {
        Guide guide = guide(language, country);
        Map<String, Object> policy = guides.policy(guide);
        String legacy = guides.legacyPath(guide);
        model.addAttribute("guide", guide);
        Map<String, String> copy = guides.pageLabels(guide);
        model.addAttribute("copy", copy);
        model.addAttribute("faq", guides.pageFaq(guide));
        model.addAttribute("canonical", seo.baseUrl() + guide.getPath());
        model.addAttribute("alternates", seo.hreflang(legacy));
        model.addAttribute("structuredData", structuredData.buildCountryGuide(language, copy.get("title"),
                copy.get("description"), seo.baseUrl() + guide.getPath(), guide.getPageModified()));
        model.addAttribute("legacyPath", legacy);
        model.addAttribute("officialSource", policy.get("source"));
        model.addAttribute("transitSource", CountryGuideService.TRANSIT_SOURCE);
        model.addAttribute("hainanSource", engine.countryRule(guide.getCode(), "hainan").get("source"));
        model.addAttribute("verifiedDate", guides.formatDate(guide, (String) policy.get("verifiedAsOf")));
        model.addAttribute("policyCurrent", engine.policyAvailableToday(guide.getCode(), guide.getPolicyType()));
        model.addAttribute("regions", localizedRegions(language));
        return "country-guide";
    }

    @PostMapping("/{language:ja|ko|th}/china-visa/{country}/check")
    public ResponseEntity<Map<String, Object>> check(@PathVariable String language, @PathVariable String country,
                                                     @RequestBody Map<String, Object> input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(checks.check(guide(language, country), input));
    }

    private Guide guide(String language, String country) {
        return guides.find(language, country).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Map<String, String> localizedRegions(String language) {
        Locale locale = Locale.forLanguageTag(language);
        Collator collator = Collator.getInstance(locale);
        Map<String, String> regions = new TreeMap<>(collator);
        Arrays.stream(Locale.getISOCountries()).filter(code -> !"CN".equals(code)).forEach(code -> {
            String name = new Locale("", code).getDisplayCountry(locale);
            regions.put(name, code);
        });
        return regions;
    }
}
