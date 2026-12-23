package com.qalens.web.admin;

import com.qalens.service.ai.AiSettingsService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** The organisation's AI switches; {@link AiSettingsService} allows organisation admins only. */
@Controller
@RequestMapping("/o/{slug}/admin/ai")
public class AiSettingsController {

    private final AiSettingsService settings;

    public AiSettingsController(AiSettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    String view(@PathVariable String slug, Model model) {
        model.addAttribute("slug", slug);
        model.addAttribute("ai", settings.view());
        return "admin-ai";
    }

    @PostMapping("/triage")
    String triage(@PathVariable String slug, @RequestParam(defaultValue = "false") boolean enabled,
                  RedirectAttributes redirect) {
        settings.setTriageAi(enabled);
        redirect.addFlashAttribute("notice", enabled
                ? "AI triage is on: the decision model now chooses severity and priority suggestions."
                : "AI triage is off: suggestions come from the neighbour vote only.");
        return "redirect:/o/" + slug + "/admin/ai";
    }
}
