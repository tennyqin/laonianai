package com.chinavisamap.controller;

import com.chinavisamap.service.PolicyRuleEngine;
import com.chinavisamap.service.SeoService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/** General transit is not limited to countries with a country-specific policy record. */
@Controller
public class TransitCheckController {
    private final PolicyRuleEngine rules;
    private final SeoService seo;
    private final List<Map<String, String>> transitPorts;

    public TransitCheckController(PolicyRuleEngine rules, SeoService seo, ObjectMapper mapper) {
        this.rules = rules;
        this.seo = seo;
        try (InputStream input = new ClassPathResource("static/ports-transit.json").getInputStream()) {
            transitPorts = mapper.readValue(input, new TypeReference<List<Map<String, String>>>() {});
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load the published 240-hour transit port list", e);
        }
    }
    @GetMapping("/transit-check")
    public String page(@RequestParam(defaultValue="en") String lang, Model model){
        lang=seo.normalizeLang(lang);
        List<Map<String,String>> places=new ArrayList<>();
        for(String code:Locale.getISOCountries()){
            if("CN".equals(code))continue;
            Map<String,String> place=new LinkedHashMap<>();place.put("code",code);
            place.put("name",new Locale("",code).getDisplayCountry("zh".equals(lang)?Locale.SIMPLIFIED_CHINESE:Locale.ENGLISH));places.add(place);
        }
        places.sort(Comparator.comparing(p->p.get("name")));
        model.addAttribute("places",places);model.addAttribute("lang",lang);model.addAttribute("todayChina",rules.today());
        model.addAttribute("lastVerified",rules.verifiedAsOf("transit"));
        model.addAttribute("canonicalUrl",seo.canonical("/transit-check",lang));model.addAttribute("hreflang",seo.hreflang("/transit-check"));
        return "transit-check";
    }

    @GetMapping("/transit-ports")
    public String ports(@RequestParam(defaultValue = "en") String lang, Model model) {
        String language = seo.normalizeLang(lang);
        model.addAttribute("lang", language);
        model.addAttribute("canonicalUrl", seo.canonical("/transit-ports", language));
        model.addAttribute("hreflang", seo.hreflang("/transit-ports"));
        model.addAttribute("lastVerified", rules.verifiedAsOf("transit"));
        model.addAttribute("transitPorts", transitPorts);
        return "transit-ports";
    }
}
