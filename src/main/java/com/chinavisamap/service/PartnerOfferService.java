package com.chinavisamap.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Local, curated partner offers. There is no remote feed or third-party widget:
 * all product links and display copy are validated when the application starts.
 */
@Service
public class PartnerOfferService {
    private static final List<String> REQUIRED = Arrays.asList(
            "id", "city", "partner", "titleEn", "titleZh", "descriptionEn", "descriptionZh",
            "ctaEn", "ctaZh", "linkEn", "linkZh");

    private final List<Map<String, Object>> offers;

    public PartnerOfferService(ObjectMapper mapper) {
        try (InputStream input = new ClassPathResource("partner-offers.json").getInputStream()) {
            List<Map<String, Object>> loaded = mapper.readValue(input, new TypeReference<List<Map<String, Object>>>() {});
            List<Map<String, Object>> validated = new ArrayList<>();
            for (Map<String, Object> offer : loaded) {
                for (String field : REQUIRED) {
                    Object value = offer.get(field);
                    if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
                        throw new IllegalStateException("Partner offer is missing " + field);
                    }
                }
                String id = String.valueOf(offer.get("id"));
                String city = String.valueOf(offer.get("city"));
                if (!id.matches("[a-z0-9-]+") || !city.matches("[a-z-]+")) {
                    throw new IllegalStateException("Invalid partner offer id or city: " + id + " / " + city);
                }
                validateKlookLink(String.valueOf(offer.get("linkEn")));
                validateKlookLink(String.valueOf(offer.get("linkZh")));
                Map<String, Object> copy = new LinkedHashMap<>(offer);
                validated.add(Collections.unmodifiableMap(copy));
            }
            this.offers = Collections.unmodifiableList(validated);
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to load required partner-offers.json", exception);
        }
    }

    public List<Map<String, String>> forCity(String citySlug, String lang) {
        if (citySlug == null || citySlug.isEmpty()) return Collections.emptyList();
        boolean zh = "zh".equals(lang);
        return offers.stream()
                .filter(offer -> citySlug.equals(offer.get("city")))
                .map(offer -> {
                    Map<String, String> view = new LinkedHashMap<>();
                    view.put("id", String.valueOf(offer.get("id")));
                    view.put("partner", String.valueOf(offer.get("partner")));
                    view.put("title", String.valueOf(offer.get(zh ? "titleZh" : "titleEn")));
                    view.put("description", String.valueOf(offer.get(zh ? "descriptionZh" : "descriptionEn")));
                    view.put("cta", String.valueOf(offer.get(zh ? "ctaZh" : "ctaEn")));
                    view.put("link", String.valueOf(offer.get(zh ? "linkZh" : "linkEn")));
                    view.put("ariaLabel", (zh ? "在 Klook 新窗口查看：" : "View on Klook in a new tab: ")
                            + offer.get(zh ? "titleZh" : "titleEn"));
                    return view;
                })
                .collect(Collectors.toList());
    }

    private void validateKlookLink(String value) {
        URI uri = URI.create(value);
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || !"affiliate.klook.com".equalsIgnoreCase(uri.getHost())
                || !"/redirect".equals(uri.getPath())
                || uri.getRawQuery() == null
                || !uri.getRawQuery().contains("aid=")) {
            throw new IllegalStateException("Unsupported Klook affiliate link");
        }
    }
}
