package com.chinavisamap.controller;

import com.chinavisamap.service.SeoService;
import com.chinavisamap.service.SiteMetadataService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Public trust pages shown in the footer: privacy, terms and contact. */
@Controller
public class LegalController {
    static final String CONTACT_EMAIL = "tennyqin1988@gmail.com";

    private final SeoService seo;
    private final SiteMetadataService metadata;

    public LegalController(SeoService seo, SiteMetadataService metadata) {
        this.seo = seo;
        this.metadata = metadata;
    }

    @GetMapping("/privacy")
    public String privacy(@RequestParam(defaultValue = "en") String lang, Model model) {
        return render("privacy", "/privacy", lang, model);
    }

    @GetMapping("/terms")
    public String terms(@RequestParam(defaultValue = "en") String lang, Model model) {
        return render("terms", "/terms", lang, model);
    }

    @GetMapping("/contact")
    public String contact(@RequestParam(defaultValue = "en") String lang, Model model) {
        return render("contact", "/contact", lang, model);
    }

    private String render(String view, String path, String lang, Model model) {
        String language = seo.normalizeLang(lang);
        model.addAttribute("lang", language);
        model.addAttribute("canonicalUrl", seo.canonical(path, language));
        model.addAttribute("hreflang", seo.hreflang(path));
        model.addAttribute("lastModified", metadata.contentLastModified());
        model.addAttribute("contactEmail", CONTACT_EMAIL);
        return view;
    }
}
