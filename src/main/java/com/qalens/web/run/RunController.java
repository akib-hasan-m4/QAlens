package com.qalens.web.run;

import com.qalens.common.RuleViolationException;
import com.qalens.service.plan.PlanService;
import com.qalens.service.run.ResultService;
import com.qalens.service.run.RunForm;
import com.qalens.service.run.RunService;
import com.qalens.service.run.RunView;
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

/** Authorization is in {@link RunService}; the tenant filter has already checked the organisation. */
@Controller
@RequestMapping("/o/{slug}/projects/{projectId}/runs")
public class RunController {

    private static final String NOTICE = "notice";
    private static final String ERROR = "error";

    private final RunService runs;
    private final PlanService plans;
    private final ResultService results;

    public RunController(RunService runs, PlanService plans, ResultService results) {
        this.runs = runs;
        this.plans = plans;
        this.results = results;
    }

    @GetMapping
    String list(@PathVariable String slug, @PathVariable Long projectId, Model model) {
        common(slug, projectId, model);
        model.addAttribute("runs", runs.list(projectId));
        return "runs/list";
    }

    /** The create form; {@code planId} preselects a plan, otherwise cases are picked from the suite tree. */
    @GetMapping("/new")
    String newRun(@PathVariable String slug, @PathVariable Long projectId,
                  @RequestParam(required = false) Long planId, Model model) {
        return createPage(slug, projectId, RunForm.fromPlan(planId), model);
    }

    @PostMapping
    String create(@PathVariable String slug, @PathVariable Long projectId,
                  @Valid @ModelAttribute("form") RunForm form, BindingResult errors,
                  Model model, HttpServletResponse response) {
        if (errors.hasErrors()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return createPage(slug, projectId, form, model);
        }
        try {
            Long id = runs.create(projectId, form);
            return "redirect:" + base(slug, projectId) + "/" + id;
        } catch (RuleViolationException e) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute(ERROR, e.getMessage());
            return createPage(slug, projectId, form, model);
        }
    }

    @GetMapping("/{id}")
    String board(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id, Model model) {
        RunView view = runs.view(projectId, id);
        boolean mayEdit = common(slug, projectId, model);
        model.addAttribute("view", view);
        model.addAttribute("assignees", mayEdit && view.run().open() ? runs.assignees(projectId) : List.of());
        return "runs/board";
    }

    /** Overall and per-assignee progress of a run, and its latest results. */
    @GetMapping("/{id}/progress")
    String progress(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id, Model model) {
        common(slug, projectId, model);
        model.addAttribute("progress", results.progress(projectId, id));
        return "runs/progress";
    }

    /** Assigns the ticked executions; an empty assignee clears them. */
    @PostMapping("/{id}/assign")
    String assign(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                  @RequestParam(required = false) List<Long> executionIds,
                  @RequestParam(required = false) Long assigneeId, RedirectAttributes redirect) {
        try {
            int count = runs.assign(projectId, id, executionIds, assigneeId);
            String cases = count == 1 ? "1 test case" : count + " test cases";
            redirect.addFlashAttribute(NOTICE, assigneeId == null ? "Unassigned " + cases + "."
                    : "Assigned " + cases + ".");
        } catch (RuleViolationException e) {
            redirect.addFlashAttribute(ERROR, e.getMessage());
        }
        return "redirect:" + base(slug, projectId) + "/" + id;
    }

    @PostMapping("/{id}/close")
    String close(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                 RedirectAttributes redirect) {
        runs.close(projectId, id);
        redirect.addFlashAttribute(NOTICE, "Run closed.");
        return "redirect:" + base(slug, projectId) + "/" + id;
    }

    private String createPage(String slug, Long projectId, RunForm form, Model model) {
        common(slug, projectId, model);
        model.addAttribute("form", form);
        model.addAttribute("plans", plans.list(projectId));
        model.addAttribute("tree", plans.caseTree(projectId));
        return "runs/new";
    }

    private boolean common(String slug, Long projectId, Model model) {
        boolean mayEdit = runs.mayEdit(projectId);
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        model.addAttribute("mayEdit", mayEdit);
        return mayEdit;
    }

    private static String base(String slug, Long projectId) {
        return "/o/" + slug + "/projects/" + projectId + "/runs";
    }
}
