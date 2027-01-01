package com.chinavisamap.controller;

import com.chinavisamap.service.CityGuideService;
import com.chinavisamap.service.CityGuideService.City;
import com.chinavisamap.service.CityGuideService.Photo;
import com.chinavisamap.service.PolicyRuleEngine;
import com.chinavisamap.service.PartnerOfferService;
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

import com.chinavisamap.service.CityTripService;
import com.chinavisamap.service.CityGuideService.Route;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import java.util.*;
import java.util.stream.Collectors;

@Controller
public class CityController {
    private final CityGuideService cities;
    private final PolicyRuleEngine rules;
    private final CityTripService trips;
    private final SeoService seo;
    private final ObjectMapper mapper;
    private final PartnerOfferService partnerOffers;

    public CityController(CityGuideService cities, PolicyRuleEngine rules,
                          SeoService seo, ObjectMapper mapper, CityTripService trips,
                          PartnerOfferService partnerOffers) {
        this.trips = trips;
        this.cities = cities;
        this.rules = rules;
        this.seo = seo;
        this.mapper = mapper;
        this.partnerOffers = partnerOffers;
    }

    @PostMapping("/api/city-trip")
    public ResponseEntity<Map<String,Object>> compare(@RequestBody Map<String,Object> input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(trips.compare(input));
    }

    private String prepare(Model model, String lang, String country, List<String> selected, String slug) {
        String code=country==null ? "" : trips.passport(country);
        if (country!=null && code.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean zh="zh".equals(lang);
        Map<String,String> passports=trips.passports(lang);
        model.addAttribute("cities",cities.all());
        model.addAttribute("routes",cities.routes().stream().filter(route -> slug==null || route.stops.contains(slug))
                .collect(Collectors.toList()));
        model.addAttribute("verified",rules.verifiedAsOf("transit"));
        model.addAttribute("personalized",country!=null);
        model.addAttribute("selected",country!=null);
        model.addAttribute("code",code);
        model.addAttribute("passportName",passports.get(code));
        model.addAttribute("passports",passports);
        model.addAttribute("preset",selected);
        if (!selected.isEmpty()) {
            Set<City> stopOptions = selected.stream().map(cities::find)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            stopOptions.addAll(cities.all());
            model.addAttribute("stopOptions", stopOptions);
            Map<String,String> places=new LinkedHashMap<>();
            Locale locale=zh?Locale.SIMPLIFIED_CHINESE:Locale.ENGLISH;
            for (String iso:Locale.getISOCountries()) {
                if (!"CN".equals(iso)) places.put(iso,new Locale("",iso).getDisplayCountry(locale));
            }
            List<Map.Entry<String,String>> regions=new ArrayList<>(places.entrySet());
            regions.sort(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER));
            model.addAttribute("regions",regions);
            model.addAttribute("sideTrips",trips.sideTrips(lang));
            model.addAttribute("portChoices",cities.portChoices(lang));
            model.addAttribute("today",rules.today());
        }
        return code;
    }

    @GetMapping("/routes/{slug}")
    public String route(@PathVariable String slug,@RequestParam(defaultValue="en") String lang,
                        @RequestParam(required=false) String country,Model model) throws JsonProcessingException {
        Route route=cities.route(slug);
        if (route==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        lang=seo.normalizeLang(lang);
        prepare(model,lang,country,route.stops,null);
        model.addAttribute("route",route);
        model.addAttribute("copy",route.copy(lang));
        model.addAttribute("stops",route.stops.stream().map(cities::find).collect(Collectors.toList()));
        model.addAttribute("suggestedDays",Integer.parseInt(route.days.split("–")[0]));
        metadata(model,lang,null,route);
        return "route";
    }

    @GetMapping("/cities")
    public String index(@RequestParam(defaultValue = "en") String lang, @RequestParam(required=false) String country,
                        Model model) throws JsonProcessingException {
        lang = seo.normalizeLang(lang);
        String code=prepare(model,lang,country,Collections.emptyList(),null);
        model.addAttribute("markers",trips.markers(code));
        metadata(model, lang, null,null);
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
        model.addAttribute("partnerOffers", partnerOffers.forCity(slug, lang));
        model.addAttribute("next", cities.find(city.next));
        model.addAttribute("area", cities.area(city, lang));
        model.addAttribute("ports", cities.cityPorts(city, lang));
        String code=prepare(model,lang,country,Collections.singletonList(slug),slug);
        boolean chosen=rules.countryExists(code);
        model.addAttribute("guilinGroup","guilin".equals(slug) && trips.group(code));
        model.addAttribute("suggestedDays",city.days);
        model.addAttribute("unilateral", chosen && rules.policyAvailableToday(code, "unilateral"));
        model.addAttribute("mutual", chosen && rules.policyAvailableToday(code, "mutual"));
        model.addAttribute("transit", chosen && rules.policyAvailableToday(code, "transit"));
        model.addAttribute("hainan", chosen && city.hainan() && rules.policyAvailableToday(code, "hainan"));
        model.addAttribute("expiry", rules.countryRule(code, "unilateral").get("policyExpiry"));
        metadata(model, lang, city,null);
        return "city";
    }

    private void metadata(Model model, String lang, City city, Route route) throws JsonProcessingException {
        boolean zh = "zh".equals(lang);
        String path = route != null ? "/routes/"+route.slug : city == null ? "/cities" : "/city/" + city.slug;
        String url = seo.canonical(path, lang);
        String title = zh ? "中国热门城市旅行指南｜免签、口岸与跨城路线" : "China City Guides | Visa-Free Travel, Transit Ports & Itineraries";
        String description = zh ? "按美食、历史、山水或夜景探索中国热门城市。查看免签条件、过境口岸、半日路线、住宿区域和点餐用语。"
                : "Explore China by food, history, scenery or skyline. Compare visa-free entry and transit ports, half-day walks, local dishes and where to stay.";
        if (city != null) {
            title = city.copy(lang).get("seoTitle");
            description = city.copy(lang).get("entryIntro");
        }
        if (route!=null) {
            title=route.title(lang)+(zh?"｜"+route.days+"天行程与免签核对":" | "+route.days+" Days & Visa Rules");
            description=route.copy(lang).get("question") + (zh
                    ? " 查看分日行程、铁路换乘，按护照、日期、口岸和前后两站核对入境条件。"
                    : " See daily plans and trains. Check your passport, dates, ports and onward journey.");
        }
        model.addAttribute("title", title);
        model.addAttribute("description", description);
        model.addAttribute("lang", lang);
        model.addAttribute("canonicalUrl", url);
        model.addAttribute("hreflang", seo.hreflang(path));
        ObjectNode root = mapper.createObjectNode().put("@context", "https://schema.org");
        ArrayNode graph = root.putArray("@graph");
        ObjectNode page = graph.addObject().put("@type", city == null && route==null ? "CollectionPage" : "WebPage")
                .put("@id", url).put("url", url).put("name", title).put("description", description)
                .put("inLanguage", lang).put("dateModified", city == null ? cities.lastModified() : city.modified);
        City featured = route!=null ? cities.find(route.stops.get(0)) : city == null ? cities.all().iterator().next() : city;
        String image = seo.baseUrl() + "/cities/" + featured.slug + ".webp";
        model.addAttribute("imageUrl", image);
        model.addAttribute("imageAlt", featured.cover.alt(lang));
        page.set("primaryImageOfPage", photo(image, featured.cover, lang));
        ArrayNode trail = page.putObject("breadcrumb").put("@type", "BreadcrumbList").putArray("itemListElement");
        item(trail, zh ? "首页" : "Home", seo.canonical("/", lang));
        item(trail, zh ? "城市指南" : "City guides", seo.canonical("/cities", lang));
        if (route!=null) {
            item(trail,route.title(lang),url);
            ObjectNode trip=page.putObject("mainEntity").put("@type","TouristTrip").put("name",route.title(lang))
                    .put("description",description).put("image",image);
            ArrayNode pathItems=trip.putObject("itinerary").put("@type","ItemList").putArray("itemListElement");
            for(String slug:route.stops) item(pathItems,cities.find(slug).display(lang),seo.canonical("/city/"+slug,lang));
            if (route.slug.endsWith("hong-kong")) item(pathItems,zh?"香港":"Hong Kong","https://www.immd.gov.hk/eng/services/visas/visit_transit.html");
        } else if (city == null) {
            ArrayNode list = page.putObject("mainEntity").put("@type", "ItemList").putArray("itemListElement");
            for (City entry : cities.all()) item(list, entry.display(lang), seo.canonical("/city/" + entry.slug, lang));
        } else {
            item(trail, city.display(lang), url);
            ArrayNode photos=page.putArray("image").add(photo(image, city.cover, lang))
                    .add(photo(seo.baseUrl() + "/cities/" + city.slug + "-local.webp", city.scene, lang));
            for(int i=0; i<city.gallery.size(); i++)
                photos.add(photo(seo.baseUrl()+"/cities/"+city.slug+"-view"+(i+1)+".webp",city.gallery.get(i),lang));
            ObjectNode place = page.putObject("mainEntity").put("@type", "TouristDestination")
                    .put("name", city.display(lang)).put("image", image).put("description", city.copy(lang).get("intro"));
            place.putObject("geo").put("@type","GeoCoordinates").put("latitude",city.lat).put("longitude",city.lon);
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
