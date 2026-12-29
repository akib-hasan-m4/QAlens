package com.qalens.web.requirement;

import com.qalens.service.requirement.RequirementService;
import com.qalens.service.requirement.TraceabilityFilter;
import com.qalens.service.requirement.TraceabilityService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** Authorization is in {@link TraceabilityService}; the tenant filter has already checked the organisation. */
@Controller
public class TraceabilityController {

    private final TraceabilityService traceability;
    private final RequirementService requirements;

    public TraceabilityController(TraceabilityService traceability, RequirementService requirements) {
        this.traceability = traceability;
        this.requirements = requirements;
    }

    @GetMapping("/o/{slug}/projects/{projectId}/traceability")
    String matrix(@PathVariable String slug, @PathVariable Long projectId,
                  @RequestParam(required = false) String show, @RequestParam(required = false) String q,
                  @RequestParam(defaultValue = "false") boolean deprecated,
                  @RequestParam(defaultValue = "1") int page, Model model) {
        TraceabilityFilter filter = new TraceabilityFilter(show, q, deprecated, page);
        model.addAttribute("matrix", traceability.matrix(projectId, filter));
        model.addAttribute("filter", filter);
        model.addAttribute("mayEdit", requirements.mayEdit(projectId));
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        return "traceability";
    }
}
