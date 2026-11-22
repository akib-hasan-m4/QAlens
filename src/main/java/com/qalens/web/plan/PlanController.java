package com.qalens.web.plan;

import com.qalens.common.RuleViolationException;
import com.qalens.service.plan.PlanForm;
import com.qalens.service.plan.PlanService;
import com.qalens.service.plan.PlanView;
import com.qalens.service.run.RunService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Authorization is in {@link PlanService}; the tenant filter has already checked the organisation. */
@Controller
@RequestMapping("/o/{slug}/projects/{projectId}/plans")
public class PlanController {

    private final PlanService plans;
    private final RunService runs;

    public PlanController(PlanService plans, RunService runs) {
        this.plans = plans;
        this.runs = runs;
    }

    @GetMapping
    String list(@PathVariable String slug, @PathVariable Long projectId, Model model) {
        return listPage(slug, projectId, PlanForm.blank(), model);
    }

    @PostMapping
    String create(@PathVariable String slug, @PathVariable Long projectId,
                  @Valid @ModelAttribute("form") PlanForm form, BindingResult errors,
                  Model model, HttpServletResponse response) {
        if (errors.hasErrors()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return listPage(slug, projectId, form, model);
        }
        Long id = plans.create(projectId, form);
        return "redirect:/o/" + slug + "/projects/" + projectId + "/plans/" + id;
    }

    @GetMapping("/{id}")
    String view(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id, Model model) {
        PlanView plan = plans.view(projectId, id);
        return detailPage(slug, projectId, plan, new PlanForm(plan.name(), plan.milestoneId()), model);
    }

    @PostMapping("/{id}")
    String update(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                  @Valid @ModelAttribute("form") PlanForm form, BindingResult errors,
                  Model model, HttpServletResponse response) {
        if (errors.hasErrors()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return detailPage(slug, projectId, plans.view(projectId, id), form, model);
        }
        plans.update(projectId, id, form);
        return "redirect:/o/" + slug + "/projects/" + projectId + "/plans/" + id;
    }

    /** Replaces the selection with the ticked cases; no ticks clears the plan. */
    @PostMapping("/{id}/cases")
    String setCases(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                    @RequestParam(required = false) List<Long> caseIds, Model model,
                    HttpServletResponse response, RedirectAttributes redirect) {
        int count;
        try {
            count = plans.setCases(projectId, id, caseIds);
        } catch (RuleViolationException e) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute("builderError", e.getMessage());
            PlanView plan = plans.view(projectId, id);
            return detailPage(slug, projectId, plan, new PlanForm(plan.name(), plan.milestoneId()), model);
        }
        redirect.addFlashAttribute("notice", count == 1 ? "Plan now has 1 test case." : "Plan now has " + count
                + " test cases.");
        return "redirect:/o/" + slug + "/projects/" + projectId + "/plans/" + id;
    }

    private String listPage(String slug, Long projectId, PlanForm form, Model model) {
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        model.addAttribute("plans", plans.list(projectId));
        model.addAttribute("milestones", plans.milestoneOptions(projectId));
        model.addAttribute("mayEdit", plans.mayEdit(projectId));
        model.addAttribute("form", form);
        return "plans";
    }

    private String detailPage(String slug, Long projectId, PlanView plan, PlanForm form, Model model) {
        boolean mayEdit = plans.mayEdit(projectId);
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        model.addAttribute("plan", plan);
        model.addAttribute("milestones", plans.milestoneOptions(projectId));
        model.addAttribute("mayEdit", mayEdit);
        model.addAttribute("form", form);
        model.addAttribute("builder", mayEdit ? plans.builder(projectId, plan.id()) : List.of());
        model.addAttribute("runs", runs.runsOfPlans(projectId, List.of(plan.id())));
        return "plan";
    }
}
