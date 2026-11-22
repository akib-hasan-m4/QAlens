package com.qalens.web.plan;

import com.qalens.service.plan.MilestoneDetail;
import com.qalens.service.plan.MilestoneForm;
import com.qalens.service.plan.MilestoneService;
import com.qalens.service.plan.MilestoneView;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** Authorization is in {@link MilestoneService}; the tenant filter has already checked the organisation. */
@Controller
@RequestMapping("/o/{slug}/projects/{projectId}/milestones")
public class MilestoneController {

    private final MilestoneService milestones;

    public MilestoneController(MilestoneService milestones) {
        this.milestones = milestones;
    }

    @GetMapping
    String list(@PathVariable String slug, @PathVariable Long projectId, Model model) {
        return listPage(slug, projectId, MilestoneForm.blank(), model);
    }

    @PostMapping
    String create(@PathVariable String slug, @PathVariable Long projectId,
                  @Valid @ModelAttribute("form") MilestoneForm form, BindingResult errors,
                  Model model, HttpServletResponse response) {
        if (errors.hasErrors()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return listPage(slug, projectId, form, model);
        }
        Long id = milestones.create(projectId, form);
        return "redirect:/o/" + slug + "/projects/" + projectId + "/milestones/" + id;
    }

    @GetMapping("/{id}")
    String view(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id, Model model) {
        MilestoneDetail detail = milestones.view(projectId, id);
        MilestoneView m = detail.milestone();
        return detailPage(slug, projectId, detail, new MilestoneForm(m.name(), m.dueDate(), m.completed()), model);
    }

    @PostMapping("/{id}")
    String update(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long id,
                  @Valid @ModelAttribute("form") MilestoneForm form, BindingResult errors,
                  Model model, HttpServletResponse response) {
        if (errors.hasErrors()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return detailPage(slug, projectId, milestones.view(projectId, id), form, model);
        }
        milestones.update(projectId, id, form);
        return "redirect:/o/" + slug + "/projects/" + projectId + "/milestones/" + id;
    }

    private String listPage(String slug, Long projectId, MilestoneForm form, Model model) {
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        model.addAttribute("milestones", milestones.list(projectId));
        model.addAttribute("mayEdit", milestones.mayEdit(projectId));
        model.addAttribute("form", form);
        return "milestones";
    }

    private String detailPage(String slug, Long projectId, MilestoneDetail detail, MilestoneForm form, Model model) {
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        model.addAttribute("m", detail.milestone());
        model.addAttribute("plans", detail.plans());
        model.addAttribute("runs", detail.runs());
        model.addAttribute("mayEdit", milestones.mayEdit(projectId));
        model.addAttribute("form", form);
        return "milestone";
    }
}
