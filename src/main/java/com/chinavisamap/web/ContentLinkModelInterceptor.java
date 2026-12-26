package com.chinavisamap.web;

import com.chinavisamap.entity.CountryDetail;
import com.chinavisamap.service.CountryCodeResolver;
import com.chinavisamap.service.StructuredDataService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.*;
import java.util.stream.Collectors;

@Component
public class ContentLinkModelInterceptor implements HandlerInterceptor {
    private final CountryCodeResolver resolver;
    private final StructuredDataService structuredDataService;
    private final List<Map<String,Object>> articles;
    private final Map<String,Map<String,Object>> priorityContent;
    private final List<String> featuredCountryCodes;
    private final Map<String,String[]> countryNames = new LinkedHashMap<>();
    private final Map<String,Set<String>> countryPolicyTypes = new LinkedHashMap<>();

    public ContentLinkModelInterceptor(CountryCodeResolver resolver, StructuredDataService structuredDataService, ObjectMapper mapper) {
        this.resolver = resolver;
        this.structuredDataService = structuredDataService;
        this.articles = loadArticles(mapper);
        this.priorityContent = loadPriorityContent(mapper);
        this.featuredCountryCodes = loadFeaturedCountryCodes(mapper);
        loadCountryNames(mapper, "unilateral.json");
        loadCountryNames(mapper, "mutual.json");
        loadCountryNames(mapper, "transit.json");
        loadCountryNames(mapper, "hainan.json");
    }

    private void loadCountryNames(ObjectMapper mapper, String fileName) {
        try {
            Map<String,CountryDetail> data = mapper.readValue(new ClassPathResource(fileName).getInputStream(), new TypeReference<Map<String,CountryDetail>>() {});
            for (Map.Entry<String,CountryDetail> entry : data.entrySet()) {
                CountryDetail c = entry.getValue(); if (c == null) continue;
                String code = resolver.routeCode(resolver.policyKey(entry.getKey()));
                countryNames.put(code, new String[]{safe(c.getName()), safe(c.getNameZh())});
                countryPolicyTypes.computeIfAbsent(code, key -> new LinkedHashSet<>()).add(c.getPolicyType());
            }
        } catch (Exception ignored) { }
    }

    private String safe(String value) { return value == null ? "" : value.trim(); }

    @Override
    @SuppressWarnings("unchecked")
    public void postHandle(HttpServletRequest request,HttpServletResponse response,Object handler,ModelAndView mav){
        if(mav==null)return;
        String uri=request.getRequestURI(); String lang="zh".equals(mav.getModel().get("lang"))?"zh":"en";
        if (uri.startsWith("/articles/") || "/visa-guide".equals(uri)) {
            List<Map<String,String>> choices = new ArrayList<>();
            for (Map.Entry<String,String[]> country : countryNames.entrySet()) {
                Map<String,String> choice = new LinkedHashMap<>();
                choice.put("code", country.getKey());
                choice.put("name", country.getValue()[0]);
                choice.put("nameZh", country.getValue()[1]);
                choices.add(choice);
            }
            choices.sort(Comparator.comparing(c -> c.get("zh".equals(lang) ? "nameZh" : "name"), String.CASE_INSENSITIVE_ORDER));
            List<Map<String,String>> featured = new ArrayList<>();
            Set<String> popularCodes = new LinkedHashSet<>();
            for (String raw : featuredCountryCodes) {
                String code = resolver.routeCode(resolver.policyKey(raw));
                for (Map<String,String> choice : choices) {
                    if (code.equals(choice.get("code")) && popularCodes.add(code)) {
                        featured.add(choice);
                        break;
                    }
                }
            }
            List<Map<String,String>> ordered = new ArrayList<>(featured);
            for (Map<String,String> choice : choices) {
                if (!popularCodes.contains(choice.get("code"))) ordered.add(choice);
            }
            mav.addObject("checkerCountries", ordered);
            mav.addObject("popularCountryCodes", popularCodes);
        }
        if (uri.startsWith("/city/") || uri.startsWith("/routes/")) {
            String slug = uri.substring(uri.lastIndexOf('/') + 1);
            articles.stream().filter(item -> uri.startsWith("/routes/")
                    ? slug.equals(item.get("featuredRoute"))
                    : ((List<?>)item.getOrDefault("featuredCities", Collections.emptyList())).contains(slug))
                    .findFirst().ifPresent(item -> mav.addObject("featuredGuide", item));
        }
        if(uri.startsWith("/country/")){
            String[] parts=uri.split("/"); String code=parts.length>2?resolver.routeCode(resolver.policyKey(parts[2])):""; String type=parts.length>3?parts[3]:"";
            List<Map<String,Object>> countryRelated=relatedArticles(code,type);
            for(Map<String,Object> item:countryRelated){
                String id=String.valueOf(item.getOrDefault("id",""));
                item.put("url","/articles/"+id+"?lang="+lang);
            }
            mav.addObject("relatedArticles",countryRelated); mav.addObject("contentLinkLang",lang);
            if("country-home".equals(mav.getViewName())){
                Map<String,Object> base=mav.getModel().get("countryExtraRoot") instanceof Map?new LinkedHashMap<>((Map<String,Object>)mav.getModel().get("countryExtraRoot")):new LinkedHashMap<>();
                Map<String,Object> priority=priorityContent.get(resolver.policyKey(code));
                if(priority!=null){
                    mergePriorityPresentation(base, priority);
                    mav.addObject("countryExtraRoot",base);
                    // The priority content is the presentation/SEO override for the
                    // selected high-value country pages. Keep the underlying policy
                    // data in country-extra.json / policy JSONs, but make the final
                    // rendered title and description use the same priority copy that
                    // is already used for the page hero and structured data.
                    if(priority.containsKey("homeSeoTitleEn")) mav.addObject("countrySeoTitleEn", priority.get("homeSeoTitleEn"));
                    if(priority.containsKey("homeSeoTitleZh")) mav.addObject("countrySeoTitleZh", priority.get("homeSeoTitleZh"));
                    if(priority.containsKey("homeSeoDescEn")) mav.addObject("countrySeoDescEn", priority.get("homeSeoDescEn"));
                    if(priority.containsKey("homeSeoDescZh")) mav.addObject("countrySeoDescZh", priority.get("homeSeoDescZh"));
                    Object intentObject=mav.getModel().get("countryIntent");
                    if(intentObject instanceof Map){
                        Map<String,Object> intent=new LinkedHashMap<>((Map<String,Object>)intentObject);
                        List<Map<String,Object>> existingEn=faqList(intent.get("faqEn"));
                        List<Map<String,Object>> existingZh=faqList(intent.get("faqZh"));
                        if(priority.get("homeCustomFaqsEn") instanceof List) intent.put("faqEn", mergeFaqs((List<?>)priority.get("homeCustomFaqsEn"), existingEn, 5));
                        if(priority.get("homeCustomFaqsZh") instanceof List) intent.put("faqZh", mergeFaqs((List<?>)priority.get("homeCustomFaqsZh"), existingZh, 5));
                        mav.addObject("countryIntent", intent);
                        // The hero answer is rendered from this final countryIntent map.
                        // Refresh the standalone model attribute as well so the controller
                        // cannot leave a stale pre-interceptor answer on priority pages.
                        String finalAnswerKey = "zh".equals(lang) ? "homeHeroAnswerZh" : "homeHeroAnswerEn";
                        if (intent.containsKey(finalAnswerKey)) {
                            // Keep the rule-engine-backed answer from CountryController.
                            // Presentation copy must not replace its date-aware policy conclusion.
                        }
                    }
                    Object profileObject=mav.getModel().get("countryProfile");
                    if(profileObject instanceof Map){
                        Map<String,Object> p=new LinkedHashMap<>((Map<String,Object>)profileObject);
                        // priority/tier stay sourced from country-extra.json. The priority-content
                        // file is presentation copy, not a second authority for country metadata.
                        p.put("heroQuestionEn",priority.getOrDefault("homeHeroQuestionEn",p.get("heroQuestionEn")));
                        p.put("heroQuestionZh",priority.getOrDefault("homeHeroQuestionZh",p.get("heroQuestionZh")));
                        p.put("heroAnswerEn",priority.getOrDefault("homeHeroAnswerEn",p.get("heroAnswerEn")));
                        p.put("heroAnswerZh",priority.getOrDefault("homeHeroAnswerZh",p.get("heroAnswerZh")));
                        p.put("introEn",priority.getOrDefault("homeIntroEn",p.get("introEn")));
                        p.put("introZh",priority.getOrDefault("homeIntroZh",p.get("introZh")));
                        mav.addObject("countryProfile",p);
                    }
                    Object related=base.get("relatedCountryCodes");
                    if(!(related instanceof List))related=priority.get("relatedCountryCodes");
                    if(related instanceof List)mav.addObject("relatedCountryCodes",normalizeRelatedCodes((List<?>)related,code));
                    rebuildStructuredData(mav,base,lang);
                } else {
                    Object related=base.get("relatedCountryCodes");
                    if(related instanceof List)mav.addObject("relatedCountryCodes",normalizeRelatedCodes((List<?>)related,code));
                }
                Object finalRelated=mav.getModel().get("relatedCountryCodes");
                Map<String,String> guideNames=new LinkedHashMap<>();
                if(finalRelated instanceof List)for(Object raw:(List<?>)finalRelated){String relatedCode=String.valueOf(raw);String[] names=countryNames.get(relatedCode);if(names!=null)guideNames.put(relatedCode,"zh".equals(lang)?names[1]:names[0]);}
                mav.addObject("relatedCountryGuideNames",guideNames);
                mav.addObject("relatedCountryNames",guideNames);
            }
        }else if(uri.startsWith("/articles/")&&partsCount(uri)==2){
            String id=uri.substring("/articles/".length()); Map<String,Object> article=findArticle(id);
            List<String> codes=article==null?Collections.emptyList():relatedCountries(article);
            mav.addObject("relatedCountryCodes",codes); Map<String,String> names=new LinkedHashMap<>();
            for(String c:codes){String[] n=countryNames.get(c);names.put(c,n==null?c:("zh".equals(lang)?n[1]:n[0]));}
            mav.addObject("relatedCountryNames",names);
            if (article != null && !"none".equals(article.get("toolIntent"))) {
                String primary = resolver.routeCode(resolver.policyKey(safe((String) article.get("primaryCountryCode"))));
                if (codes.contains(primary) && countryNames.containsKey(primary)) {
                    Set<String> types = countryPolicyTypes.getOrDefault(primary, Collections.emptySet());
                    String topic = String.valueOf(article.getOrDefault("topicCluster", ""));
                    String route = "transit".equals(topic) && types.contains("transit") ? "transit240"
                            : "hainan".equals(topic) && types.contains("hainan") ? "hainan"
                            : "direct".equals(article.get("checkerRoute")) && types.contains("unilateral") ? "direct" : "auto";
                    String anchor = "dates".equals(article.get("toolIntent")) && types.contains("unilateral")
                            ? "stay-calculator" : "eligibility-checker";
                    mav.addObject("articleCheckerUrl", "/country/" + primary + "?lang=" + lang
                            + "&entryMode=" + route + ("transit240".equals(route) ? "&purpose=transit" : "") + "#" + anchor);
                    mav.addObject("articlePrimaryCountryCode", primary);
                    mav.addObject("articlePrimaryCountryName", names.get(primary));
                    mav.addObject("articleCheckerRoute", route);
                }
            }
            mav.addObject("relatedArticles",relatedArticlesForArticle(article, lang));
            mav.addObject("contentLinkLang",lang);
        }
    }

    private void mergePriorityPresentation(Map<String,Object> base,Map<String,Object> priority){
        String[] presentationKeys={"homeSeoTitleEn","homeSeoDescEn","homeSeoTitleZh","homeSeoDescZh","homeHeroQuestionEn","homeHeroQuestionZh","homeHeroAnswerEn","homeHeroAnswerZh","homeIntroEn","homeIntroZh","homeImportantNotesEn","homeImportantNotesZh","homeCustomFaqsEn","homeCustomFaqsZh","directVisaFree"};
        for(String key:presentationKeys)if(priority.containsKey(key))base.put(key,priority.get(key));
        // Do not overwrite priority/tier/route identity or the canonical recommendation list.
        // Those remain owned by country-extra.json when present.
    }

    @SuppressWarnings("unchecked")
    private List<Map<String,Object>> faqList(Object value){
        if(!(value instanceof List)) return new ArrayList<>();
        List<Map<String,Object>> result=new ArrayList<>();
        for(Object item:(List<?>)value) if(item instanceof Map) result.add(new LinkedHashMap<>((Map<String,Object>)item));
        return result;
    }

    private List<Map<String,Object>> mergeFaqs(List<?> priorityFaqs,List<Map<String,Object>> existing,int limit){
        List<Map<String,Object>> result=new ArrayList<>();
        Set<String> questions=new LinkedHashSet<>();
        addUniqueFaqs(result,questions,priorityFaqs,limit);
        addUniqueFaqs(result,questions,existing,limit);
        return result;
    }

    private void addUniqueFaqs(List<Map<String,Object>> result,Set<String> questions,Object source,int limit){
        if(source instanceof List){
            for(Object item:(List<?>)source){
                if(!(item instanceof Map)||result.size()>=limit)continue;
                Map<?,?> raw=(Map<?,?>)item;
                String q=String.valueOf(raw.get("q")==null?"":raw.get("q")).trim();
                String a=String.valueOf(raw.get("a")==null?"":raw.get("a")).trim();
                String key=normalizeFaqQuestion(q);
                if(q.isEmpty()||a.isEmpty()||key.isEmpty()||!questions.add(key))continue;
                Map<String,Object> faq=new LinkedHashMap<>();faq.put("q",q);faq.put("a",a);faq.put("first",result.isEmpty());result.add(faq);
            }
        }
    }

    private String normalizeFaqQuestion(String value){
        return value==null?"":value.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\p{P}\\p{S}]","").replaceAll("\\s+","").trim();
    }

    @SuppressWarnings("unchecked")
    private void rebuildStructuredData(ModelAndView mav,Map<String,Object> base,String lang){
        Object verified = mav.getModel().get("lastVerified");
        if (verified != null) base.put("lastVerified", verified);
        Object country=mav.getModel().get("detailCountry"),types=mav.getModel().get("availableTypes"),canonical=mav.getModel().get("canonicalUrl");
        if(!(country instanceof CountryDetail)||!(types instanceof List)||canonical==null)return;
        Map<String,CountryDetail> details=new LinkedHashMap<>(); Object policies=mav.getModel().get("availablePolicies");
        if(policies instanceof List)for(Object p:(List<?>)policies)if(p instanceof CountryDetail)details.put(((CountryDetail)p).getPolicyType(),(CountryDetail)p);
        mav.addObject("structuredData",structuredDataService.buildCountryHome((CountryDetail)country,lang,String.valueOf(canonical),base,(List<String>)types,details));
    }

    private List<String> normalizeRelatedCodes(List<?> raw,String currentCode){
        List<String> result=new ArrayList<>();
        for(Object item:raw){String value=String.valueOf(item).trim();if(value.isEmpty())continue;String canonical=resolver.routeCode(resolver.policyKey(value));if(canonical.isEmpty()||canonical.equals(currentCode)||!countryNames.containsKey(canonical))continue;if(!result.contains(canonical))result.add(canonical);if(result.size()>=6)break;}
        return result;
    }

    private int partsCount(String uri){return(int)Arrays.stream(uri.split("/",-1)).filter(s->!s.isEmpty()).count();}
    /**
     * Build a small, route-aware article cluster for country pages.
     *
     * First prefer articles explicitly linked to the country. If a country has
     * fewer than four such articles, fill the remaining slots with globally
     * relevant articles for the selected route/topic. This keeps the internal
     * link graph dense for long-tail countries without pretending that a generic
     * article is country-specific.
     */
    private List<Map<String,Object>> relatedArticles(String code,String type){
        List<Map<String,Object>> ranked = new ArrayList<>(articles);
        ranked.sort((a,b)->{
            int sb=score(b,code,type), sa=score(a,code,type);
            if(sb!=sa)return Integer.compare(sb,sa);
            String bt=String.valueOf(b.getOrDefault("publishAt","")),at=String.valueOf(a.getOrDefault("publishAt",""));
            int byDate=bt.compareTo(at);
            if(byDate!=0)return byDate;
            return String.valueOf(a.getOrDefault("id","")).compareTo(String.valueOf(b.getOrDefault("id","")));
        });
        List<Map<String,Object>> out=new ArrayList<>();
        Set<String> used=new LinkedHashSet<>();
        // Keep at least the strongest country-specific matches at the top.
        for(Map<String,Object> a:ranked){
            if(!belongsToCountry(a,code)) continue;
            Map<String,Object> copy=new LinkedHashMap<>(a);
            out.add(copy); used.add(String.valueOf(a.getOrDefault("id","")));
            if(out.size()>=4) break;
        }
        // Fill the cluster with route-relevant articles when country coverage is thin.
        for(Map<String,Object> a:ranked){
            if(out.size()>=6) break;
            String id=String.valueOf(a.getOrDefault("id",""));
            if(used.contains(id)) continue;
            if(score(a,code,type)<15) continue;
            if(a.get("primaryCountryCode")!=null && !resolver.policyKey(String.valueOf(a.get("primaryCountryCode"))).equals(resolver.policyKey(code))) continue;
            Map<String,Object> copy=new LinkedHashMap<>(a);
            out.add(copy); used.add(id);
        }
        return out;
    }

    private boolean belongsToCountry(Map<String,Object> article,String code){Object raw=article.get("relatedCountryCodes");if(!(raw instanceof List))return false;for(Object item:(List<?>)raw)if(resolver.routeCode(resolver.policyKey(String.valueOf(item))).equals(code))return true;return false;}
    private int score(Map<String,Object>a,String code,String type){int score=0;String category=String.valueOf(a.getOrDefault("categoryEn",""));String text=(String.valueOf(a.getOrDefault("titleEn",""))+" "+String.valueOf(a.getOrDefault("titleZh",""))+" "+String.valueOf(a.getOrDefault("summaryEn",""))+" "+String.valueOf(a.getOrDefault("summaryZh",""))).toLowerCase(Locale.ROOT);String cluster=String.valueOf(a.getOrDefault("topicCluster",""));if("transit".equals(type)){if(category.toLowerCase(Locale.ROOT).contains("visa"))score+=20;if(containsTag(a,"Transit"))score+=30;if(containsTag(a,"240-hour"))score+=30;if("transit".equals(cluster))score+=45;if(text.contains("transit")||text.contains("过境"))score+=15;}else if("hainan".equals(type)){if("hainan".equals(cluster))score+=45;if(text.contains("hainan")||text.contains("海南"))score+=20;}else if("unilateral".equals(type)||"mutual".equals(type)){if(category.toLowerCase(Locale.ROOT).contains("visa-free")||category.toLowerCase(Locale.ROOT).contains("country visa"))score+=15;if(containsTag(a,"Visa-Free"))score+=25;if("direct-eligibility".equals(cluster)||"agreement-and-duration".equals(cluster)||"purpose-and-activity".equals(cluster))score+=20;if(text.contains("visa-free")||text.contains("免签"))score+=15;}Map<String,Object> priority=priorityContent.get(resolver.policyKey(code));if(priority!=null)score+=Math.max(0,20-number(priority.get("priority"),999)/10);return score;}
    private int number(Object value,int fallback){try{return Integer.parseInt(String.valueOf(value));}catch(Exception e){return fallback;}}
    private boolean containsTag(Map<String,Object>a,String k){Object t=a.get("tagsEn");if(!(t instanceof List))return false;return((List<?>)t).stream().anyMatch(v->String.valueOf(v).toLowerCase(Locale.ROOT).contains(k.toLowerCase(Locale.ROOT)));}
    // General planning guides often list sample countries. Prioritise the next travel
    // question over incidental country matches, then keep the existing ranking.
    private List<String> planningSeries(String id, String cluster) {
        if ("calculate-visafree-stay-days-china".equals(id) || "china-visafree-multiple-entry-rules".equals(id)
                || "stay-calculation".equals(cluster)) {
            return Arrays.asList("calculate-visafree-stay-days-china", "china-visafree-multiple-entry-rules",
                    "multi-city-travel-240-hour-china-transit", "return-onward-ticket-china-visafree",
                    "can-i-extend-visafree-stay-inside-china", "24h-accommodation-registration-china");
        }
        if ("transit".equals(cluster)) {
            return Arrays.asList("leave-airport-china-24-hour-transit", "separate-tickets-china-transit-visa-free",
                    "change-airports-china-visa-free-transit", "two-mainland-stops-china-transit",
                    "multi-city-travel-240-hour-china-transit", "transit-visafree-rejection-reasons");
        }
        List<String> arrival = Arrays.asList("hotel-booking-proof-china-visafree", "24h-accommodation-registration-china",
                "cash-mobile-payment-china-foreign-tourist", "mobile-internet-sim-esim-china-travel",
                "public-transport-tips-china-subway-high-speed-rail", "china-foreign-tourist-train-ticket-refund-change-rules");
        if (arrival.contains(id)) return arrival;
        return Collections.emptyList();
    }

    private List<Map<String,Object>> relatedArticlesForArticle(Map<String,Object> current, String lang){
        if(current==null)return Collections.emptyList();
        String id=String.valueOf(current.getOrDefault("id",""));
        List<String> codes=relatedCountries(current);
        String category=String.valueOf(current.getOrDefault("categoryEn",""));
        String currentCluster=String.valueOf(current.getOrDefault("topicCluster",""));
        String body = String.valueOf(current.get("zh".equals(lang) ? "contentZh" : "contentEn"));
        // Hand-picked follow-ups take precedence. Avoid repeating a link from the text.
        if (current.get("nextGuides") instanceof List) {
            return ((List<?>)current.get("nextGuides")).stream().map(String::valueOf)
                    .filter(next -> !id.equals(next) && !body.contains("/articles/" + next + "?"))
                    .map(this::findArticle).filter(Objects::nonNull).limit(3).collect(Collectors.toList());
        }
        List<String> series=planningSeries(id,currentCluster);
        return articles.stream().filter(a -> !id.equals(a.get("id"))
                && !body.contains("/articles/" + a.get("id") + "?")
                && (a.get("primaryCountryCode") == null || belongsToAnyCountry(a, codes)))
                .sorted((a,b)->{
            int left=series.indexOf(a.get("id")), right=series.indexOf(b.get("id"));
            if (left!=right) return Integer.compare(left<0?Integer.MAX_VALUE:left,right<0?Integer.MAX_VALUE:right);
            int sb=articleLinkScore(b,codes,category,currentCluster),sa=articleLinkScore(a,codes,category,currentCluster);
            if(sb!=sa)return Integer.compare(sb,sa);
            return String.valueOf(b.getOrDefault("publishAt","")).compareTo(String.valueOf(a.getOrDefault("publishAt","")));
        }).limit(3).collect(Collectors.toList());
    }
    private int articleLinkScore(Map<String,Object>a,List<String> codes,String category,String currentCluster){
        int score=0;
        if(category.equalsIgnoreCase(String.valueOf(a.getOrDefault("categoryEn",""))))score+=25;
        if(belongsToAnyCountry(a,codes))score+=100;
        String cluster=String.valueOf(a.getOrDefault("topicCluster",""));
        if(!currentCluster.isEmpty() && currentCluster.equals(cluster))score+=55;
        if(containsTag(a,"Visa-Free"))score+=8;
        if(containsTag(a,"Transit"))score+=8;
        return score;
    }
    private boolean belongsToAnyCountry(Map<String,Object>a,List<String> codes){
        if(codes==null||codes.isEmpty())return false;
        for(String code:codes)if(belongsToCountry(a,code))return true;
        return false;
    }

    private List<String> relatedCountries(Map<String,Object>a){Object raw=a.get("relatedCountryCodes");if(!(raw instanceof List))return Collections.emptyList();return normalizeRelatedCodes((List<?>)raw,"");}
    private Map<String,Object> findArticle(String id){return articles.stream().filter(a->id.equals(String.valueOf(a.get("id")))).findFirst().orElse(null);}
    private List<Map<String,Object>> loadArticles(ObjectMapper m){try{JsonNode r=m.readTree(new ClassPathResource("articles.json").getInputStream());JsonNode c=r.isObject()&&r.has("content")?r.get("content"):r;if(c.isTextual())c=m.readTree(c.asText());return m.convertValue(c,new TypeReference<List<Map<String,Object>>>(){});}catch(Exception e){return Collections.emptyList();}}
    private Map<String,Map<String,Object>> loadPriorityContent(ObjectMapper m){try{JsonNode r=m.readTree(new ClassPathResource("priority-country-content.json").getInputStream());return m.convertValue(r,new TypeReference<Map<String,Map<String,Object>>>(){});}catch(Exception e){return Collections.emptyMap();}}
    private List<String> loadFeaturedCountryCodes(ObjectMapper m){
        try{
            JsonNode codes=m.readTree(new ClassPathResource("data.json").getInputStream()).get("featuredCountryCodes");
            if(codes==null||!codes.isArray())return Collections.emptyList();
            List<String> result=new ArrayList<>();
            for(JsonNode code:codes)result.add(code.asText());
            return result;
        }catch(Exception e){return Collections.emptyList();}
    }
}
