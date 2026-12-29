package com.qalens.web.requirement;

import com.qalens.service.ai.ScenarioService;
import com.qalens.service.ai.ScenarioSuggestions;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;

/** Authorization is in {@link ScenarioService}; the tenant filter has already checked the organisation. */
@Controller
public class ScenarioController {

    private final ScenarioService scenarios;

    public ScenarioController(ScenarioService scenarios) {
        this.scenarios = scenarios;
    }

    /** HTMX gets just the panel; a plain post gets it on a page of its own. */
    @PostMapping("/o/{slug}/projects/{projectId}/requirements/{id}/suggest-scenarios")
    String suggest(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                   @RequestHeader(value = "HX-Request", required = false) String htmx, Model model,
                   HttpServletResponse response) {
        ScenarioSuggestions found = scenarios.suggest(projectId, id);
        model.addAttribute("s", found);
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        if (htmx != null) {
            return "scenarios :: panel";
        }
        if (!found.gap()) {
            response.setStatus(HttpStatus.CONFLICT.value());
        }
        return "scenarios";
    }
}
