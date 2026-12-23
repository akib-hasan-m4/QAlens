package com.qalens.web.defect;

import com.qalens.common.RuleViolationException;
import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import com.qalens.service.defect.DefectDetail;
import com.qalens.service.defect.DefectDraft;
import com.qalens.service.defect.DefectFilter;
import com.qalens.service.defect.DefectForm;
import com.qalens.service.defect.DefectService;
import com.qalens.service.defect.LinkedResult;
import com.qalens.service.defect.TransitionForm;
import com.qalens.service.triage.DefectSuggestionService;
import com.qalens.service.triage.TriageApplyForm;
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

/** Authorization is in {@link DefectService}; the tenant filter has already checked the organisation. */
@Controller
@RequestMapping("/o/{slug}/projects/{projectId}/defects")
public class DefectController {

    private static final String NOTICE = "notice";
    private static final String ERROR = "error";

    private final DefectService defects;
    private final DefectSuggestionService suggestions;

    public DefectController(DefectService defects, DefectSuggestionService suggestions) {
        this.defects = defects;
        this.suggestions = suggestions;
    }

    @GetMapping
    String list(@PathVariable String slug, @PathVariable Long projectId,
                @RequestParam(required = false) String status, @RequestParam(required = false) String q,
                @RequestParam(defaultValue = "false") boolean mine, Model model) {
        DefectFilter filter = new DefectFilter(status, q, mine);
        common(slug, projectId, model);
        model.addAttribute("filter", filter);
        model.addAttribute("defects", defects.list(projectId, filter));
        model.addAttribute("statuses", DefectStatus.values());
        return "defects/list";
    }

    /** The new-defect form; with {@code resultId} it is filled in from that failing result and will link to it. */
    @GetMapping("/new")
    String newDefect(@PathVariable String slug, @PathVariable Long projectId,
                     @RequestParam(required = false) Long resultId, Model model, HttpServletResponse response) {
        if (resultId == null) {
            return newPage(slug, projectId, DefectForm.blank(), null, model);
        }
        try {
            DefectDraft draft = defects.draftFromResult(projectId, resultId);
            return newPage(slug, projectId, draft.form(), draft.source(), model);
        } catch (RuleViolationException e) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute(ERROR, e.getMessage());
            return newPage(slug, projectId, DefectForm.blank(), null, model);
        }
    }

    @PostMapping
    String create(@PathVariable String slug, @PathVariable Long projectId,
                  @Valid @ModelAttribute("form") DefectForm form, BindingResult errors,
                  @RequestParam(required = false) Long duplicateOfId, Model model,
                  HttpServletResponse response, RedirectAttributes redirect) {
        LinkedResult source = null;
        try {
            source = form.resultId() == null ? null : defects.sourceResult(projectId, form.resultId());
            if (errors.hasErrors()) {
                response.setStatus(HttpStatus.BAD_REQUEST.value());
                return newPage(slug, projectId, form, source, model);
            }
            Long id = defects.create(projectId, form, duplicateOfId);
            redirect.addFlashAttribute(NOTICE, duplicateOfId != null ? "Defect filed as a duplicate."
                    : source == null ? "Defect filed." : "Defect filed and linked to the result.");
            return "redirect:" + base(slug, projectId) + "/" + id;
        } catch (RuleViolationException e) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute(ERROR, e.getMessage());
            return newPage(slug, projectId, form, source, model);
        }
    }

    @GetMapping("/{id}")
    String view(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id, Model model) {
        DefectDetail d = defects.view(projectId, id);
        return detailPage(slug, projectId, d, new DefectForm(d.title(), d.description(), d.severity(), d.priority(),
                d.component(), d.assigneeId(), d.externalRef(), null), model);
    }

    @PostMapping("/{id}")
    String update(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                  @Valid @ModelAttribute("form") DefectForm form, BindingResult errors, Model model,
                  HttpServletResponse response, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute("editOpen", true);
            return detailPage(slug, projectId, defects.view(projectId, id), form, model);
        }
        try {
            defects.update(projectId, id, form);
            redirect.addFlashAttribute(NOTICE, "Defect saved.");
            return "redirect:" + base(slug, projectId) + "/" + id;
        } catch (RuleViolationException e) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute(ERROR, e.getMessage());
            model.addAttribute("editOpen", true);
            return detailPage(slug, projectId, defects.view(projectId, id), form, model);
        }
    }

    @PostMapping("/{id}/transition")
    String transition(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                      @Valid @ModelAttribute TransitionForm form, BindingResult errors,
                      RedirectAttributes redirect, HttpServletResponse response, Model model) {
        if (errors.hasErrors()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute(ERROR, "Choose a valid status change.");
            DefectDetail d = defects.view(projectId, id);
            return detailPage(slug, projectId, d, new DefectForm(d.title(), d.description(), d.severity(),
                    d.priority(), d.component(), d.assigneeId(), d.externalRef(), null), model);
        }
        try {
            defects.transition(projectId, id, form);
            redirect.addFlashAttribute(NOTICE, "Moved to " + form.to().label() + ".");
        } catch (RuleViolationException e) {
            redirect.addFlashAttribute(ERROR, e.getMessage());
        }
        return "redirect:" + base(slug, projectId) + "/" + id;
    }

    /** Duplicate and triage suggestions for the new-defect form, as the user types (HTMX, debounced). */
    @PostMapping("/suggestions")
    String draftSuggestions(@PathVariable String slug, @PathVariable Long projectId,
                            @RequestParam(required = false) String title,
                            @RequestParam(required = false) String description, Model model) {
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        model.addAttribute("s", suggestions.forDraft(projectId, title, description));
        model.addAttribute("mayMarkDuplicate", defects.mayMarkDuplicate(projectId));
        return "defects/suggestions :: draft";
    }

    /** Similar defects and triage suggestions for a filed defect (HTMX, loaded with the page). */
    @PostMapping("/{id}/suggestions")
    String defectSuggestions(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                             Model model) {
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        model.addAttribute("s", suggestions.forDefect(projectId, id));
        model.addAttribute("defect", defects.view(projectId, id));
        return "defects/suggestions :: filed";
    }

    /** Applies the triage suggestions the user accepted. */
    @PostMapping("/{id}/triage")
    String applyTriage(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                       @Valid @ModelAttribute TriageApplyForm form, BindingResult errors,
                       RedirectAttributes redirect) {
        if (errors.hasErrors() || form.isEmpty()) {
            redirect.addFlashAttribute(ERROR, "Choose a suggestion to apply.");
        } else {
            suggestions.apply(projectId, id, form);
            redirect.addFlashAttribute(NOTICE, "Triage suggestion applied.");
        }
        return "redirect:" + base(slug, projectId) + "/" + id;
    }

    @PostMapping("/{id}/links/{resultId}/remove")
    String unlink(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                  @PathVariable Long resultId, RedirectAttributes redirect) {
        defects.unlink(projectId, resultId, id);
        redirect.addFlashAttribute(NOTICE, "Result unlinked.");
        return "redirect:" + base(slug, projectId) + "/" + id;
    }

    private String newPage(String slug, Long projectId, DefectForm form, LinkedResult source, Model model) {
        common(slug, projectId, model);
        model.addAttribute("form", form);
        model.addAttribute("source", source);
        return "defects/new";
    }

    private String detailPage(String slug, Long projectId, DefectDetail d, DefectForm form, Model model) {
        common(slug, projectId, model);
        model.addAttribute("defect", d);
        model.addAttribute("form", form);
        return "defects/detail";
    }

    private void common(String slug, Long projectId, Model model) {
        boolean mayReport = defects.mayReport(projectId);
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        model.addAttribute("mayReport", mayReport);
        model.addAttribute("severities", DefectSeverity.values());
        model.addAttribute("priorities", DefectPriority.values());
        model.addAttribute("assignees", mayReport ? defects.assignees(projectId) : List.of());
    }

    private static String base(String slug, Long projectId) {
        return "/o/" + slug + "/projects/" + projectId + "/defects";
    }
}
