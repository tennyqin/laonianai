package com.chinavisamap.controller;

import com.chinavisamap.service.CityGuideService;
import com.chinavisamap.service.CityGuideService.City;
import com.chinavisamap.service.CityGuideService.Photo;
import com.chinavisamap.service.CountryCodeResolver;
import com.chinavisamap.service.PolicyRuleEngine;
import com.chinavisamap.service.SeoService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@Controller
public class CityController {
    private final CityGuideService cities;
    private final PolicyRuleEngine rules;
    private final CountryCodeResolver resolver;
    private final SeoService seo;
    private final ObjectMapper mapper;

    public CityController(CityGuideService cities, PolicyRuleEngine rules, CountryCodeResolver resolver,
                          SeoService seo, ObjectMapper mapper) {
        this.cities = cities;
        this.rules = rules;
        this.resolver = resolver;
        this.seo = seo;
        this.mapper = mapper;
    }

    @GetMapping("/cities")
    public String index(@RequestParam(defaultValue = "en") String lang, Model model) throws JsonProcessingException {
        lang = seo.normalizeLang(lang);
        model.addAttribute("cities", cities.all());
        model.addAttribute("personalized", false);
        metadata(model, lang, null);
        return "cities";
    }

    @GetMapping("/city/{slug}")
    public String guide(@PathVariable String slug, @RequestParam(defaultValue = "en") String lang,
                        @RequestParam(required = false) String country, Model model) throws JsonProcessingException {
        City city = cities.find(slug);
        if (city == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        lang = seo.normalizeLang(lang);
        model.addAttribute("city", city);
        model.addAttribute("copy", city.copy(lang));
        model.addAttribute("next", cities.find(city.next));
        model.addAttribute("area", cities.area(city, lang));
        model.addAttribute("ports", cities.cityPorts(city, lang));
        model.addAttribute("verified", rules.verifiedAsOf("transit"));
        Map<String, String> choices = rules.passportChoices(lang);
        model.addAttribute("passports", choices);
        String code = resolver.routeCode(resolver.policyKey(country));
        boolean other = "other".equals(code);
        boolean chosen = choices.containsKey(code);
        if (!code.isEmpty() && !chosen && !other) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        model.addAttribute("personalized", country != null);
        model.addAttribute("code", code);
        model.addAttribute("passportName", choices.get(code));
        model.addAttribute("selected", chosen || other);
        model.addAttribute("unilateral", chosen && rules.policyAvailableToday(code, "unilateral"));
        model.addAttribute("mutual", chosen && rules.policyAvailableToday(code, "mutual"));
        model.addAttribute("transit", chosen && rules.policyAvailableToday(code, "transit"));
        model.addAttribute("hainan", chosen && "sanya".equals(slug) && rules.policyAvailableToday(code, "hainan"));
        model.addAttribute("expiry", rules.countryRule(code, "unilateral").get("policyExpiry"));
        metadata(model, lang, city);
        return "city";
    }

    private void metadata(Model model, String lang, City city) throws JsonProcessingException {
        boolean zh = "zh".equals(lang);
        String path = city == null ? "/cities" : "/city/" + city.slug;
        String url = seo.canonical(path, lang);
        String title = zh ? "中国热门城市旅行指南｜免签、口岸与跨城路线" : "China City Guides | Visa-Free Travel, Transit Ports & Itineraries";
        String description = zh ? "按美食、历史、山水或夜景探索中国热门城市。查看免签条件、过境口岸、半日路线、住宿区域和点餐用语。"
                : "Explore China by food, history, scenery or skyline. Compare visa-free entry and transit ports, half-day walks, local dishes and where to stay.";
        if (city != null) {
            title = city.copy(lang).get("seoTitle");
            description = city.copy(lang).get("entryIntro");
        }
        model.addAttribute("title", title);
        model.addAttribute("description", description);
        model.addAttribute("lang", lang);
        model.addAttribute("canonicalUrl", url);
        model.addAttribute("hreflang", seo.hreflang(path));
        ObjectNode root = mapper.createObjectNode().put("@context", "https://schema.org");
        ArrayNode graph = root.putArray("@graph");
        ObjectNode page = graph.addObject().put("@type", city == null ? "CollectionPage" : "WebPage")
                .put("@id", url).put("url", url).put("name", title).put("description", description)
                .put("inLanguage", lang).put("dateModified", city == null ? cities.lastModified() : city.modified);
        City featured = city == null ? cities.all().iterator().next() : city;
        String image = seo.baseUrl() + "/cities/" + featured.slug + ".webp";
        model.addAttribute("imageUrl", image);
        model.addAttribute("imageAlt", featured.cover.alt(lang));
        page.set("primaryImageOfPage", photo(image, featured.cover, lang));
        ArrayNode trail = page.putObject("breadcrumb").put("@type", "BreadcrumbList").putArray("itemListElement");
        item(trail, zh ? "首页" : "Home", seo.canonical("/", lang));
        item(trail, zh ? "城市指南" : "City guides", seo.canonical("/cities", lang));
        if (city == null) {
            ArrayNode list = page.putObject("mainEntity").put("@type", "ItemList").putArray("itemListElement");
            for (City entry : cities.all()) item(list, entry.display(lang), seo.canonical("/city/" + entry.slug, lang));
        } else {
            item(trail, city.display(lang), url);
            page.putArray("image").add(photo(image, city.cover, lang))
                    .add(photo(seo.baseUrl() + "/cities/" + city.slug + "-local.webp", city.scene, lang));
            ObjectNode place = page.putObject("mainEntity").put("@type", "TouristDestination")
                    .put("name", city.display(lang)).put("image", image).put("description", city.copy(lang).get("intro"));
            ArrayNode stops = place.putArray("includesAttraction");
            city.stops.forEach(stop -> stops.addObject().put("@type", "TouristAttraction")
                    .put("name", zh ? stop.nameZh : stop.name)
                    .put("alternateName", zh ? stop.name : stop.nameZh));
        }
        model.addAttribute("structuredData", mapper.writeValueAsString(root).replace("<", "\\u003c"));
    }

    private ObjectNode photo(String url, Photo photo, String lang) {
        return mapper.createObjectNode().put("@type", "ImageObject").put("contentUrl", url)
                .put("caption", photo.alt(lang)).put("creditText", photo.author + " / Needpix")
                .put("isBasedOn", photo.source).put("license", "https://creativecommons.org/publicdomain/zero/1.0/");
    }

    private void item(ArrayNode items, String name, String url) {
        items.addObject().put("@type", "ListItem").put("position", items.size()).put("name", name).put("item", url);
    }
}
