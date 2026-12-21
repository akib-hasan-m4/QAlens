package com.qalens.web.run;

import com.qalens.common.RuleViolationException;
import com.qalens.domain.ResultOutcome;
import com.qalens.service.defect.DefectService;
import com.qalens.service.run.EvidenceFile;
import com.qalens.service.run.RecordedResult;
import com.qalens.service.run.ResultForm;
import com.qalens.service.run.ResultService;
import com.qalens.service.run.RunService;
import com.qalens.service.run.UploadedFile;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * One execution: its frozen steps, its result history and evidence, and recording a result. Authorization is in the
 * services; the tenant filter has already checked the organisation.
 */
@Controller
@RequestMapping("/o/{slug}/projects/{projectId}/runs/{runId}/executions/{executionId}")
public class ExecutionController {

    private static final String NOTICE = "notice";
    private static final String ERROR = "error";

    /** Evidence is never rendered by the browser in the application's origin, whatever its type. */
    private static final String DOWNLOAD_CSP = "default-src 'none'; sandbox";

    private final RunService runs;
    private final ResultService results;
    private final DefectService defects;

    public ExecutionController(RunService runs, ResultService results, DefectService defects) {
        this.runs = runs;
        this.results = results;
        this.defects = defects;
    }

    @GetMapping
    String execution(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long runId,
                     @PathVariable Long executionId, Model model) {
        return page(slug, projectId, runId, executionId, ResultForm.blank(), model);
    }

    @PostMapping("/result")
    String record(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long runId,
                  @PathVariable Long executionId, @Valid @ModelAttribute("form") ResultForm form,
                  BindingResult errors, @RequestParam(name = "files", required = false) List<MultipartFile> files,
                  Model model, HttpServletResponse response, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            return page(slug, projectId, runId, executionId, form, model);
        }
        try {
            RecordedResult done = results.record(projectId, runId, executionId, form, uploads(files));
            redirect.addFlashAttribute(NOTICE, done.notice("Result recorded."));
            return "redirect:" + base(slug, projectId, runId, executionId);
        } catch (RuleViolationException e) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute(ERROR, e.getMessage());
            return page(slug, projectId, runId, executionId, form, model);
        }
    }

    @PostMapping("/results/{resultId}/attachments")
    String attach(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long runId,
                  @PathVariable Long executionId, @PathVariable Long resultId,
                  @RequestParam(name = "files", required = false) List<MultipartFile> files,
                  RedirectAttributes redirect) {
        try {
            RecordedResult done = results.attach(projectId, runId, executionId, resultId, uploads(files));
            redirect.addFlashAttribute(NOTICE, done.notice("Evidence added."));
        } catch (RuleViolationException e) {
            redirect.addFlashAttribute(ERROR, e.getMessage());
        }
        return "redirect:" + base(slug, projectId, runId, executionId);
    }

    /** Links a failed or blocked result to an existing defect of the project. */
    @PostMapping("/results/{resultId}/defects")
    String linkDefect(@PathVariable String slug, @PathVariable Long projectId, @PathVariable Long runId,
                      @PathVariable Long executionId, @PathVariable Long resultId,
                      @RequestParam(required = false) Long defectId, RedirectAttributes redirect) {
        if (defectId == null) {
            redirect.addFlashAttribute(ERROR, "Choose the defect to link.");
        } else {
            try {
                // Scope the result to this execution first, so a result id from elsewhere is a 404 here too.
                results.requireResult(projectId, runId, executionId, resultId);
                boolean added = defects.link(projectId, resultId, defectId);
                redirect.addFlashAttribute(NOTICE, added ? "Linked to D" + defectId + "."
                        : "That defect was already linked to this result.");
            } catch (RuleViolationException e) {
                redirect.addFlashAttribute(ERROR, e.getMessage());
            }
        }
        return "redirect:" + base(slug, projectId, runId, executionId);
    }

    /** Sent as a download under the stored type, never inline, so an uploaded page or SVG cannot run here. */
    @GetMapping("/results/{resultId}/attachments/{attachmentId}")
    ResponseEntity<Resource> download(@PathVariable Long projectId, @PathVariable Long runId,
                                      @PathVariable Long executionId, @PathVariable Long resultId,
                                      @PathVariable Long attachmentId) {
        EvidenceFile file = results.evidence(projectId, runId, executionId, resultId, attachmentId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build()
                                .toString())
                .header("Content-Security-Policy", DOWNLOAD_CSP)
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }

    private String page(String slug, Long projectId, Long runId, Long executionId, ResultForm form, Model model) {
        var detail = runs.execution(projectId, runId, executionId);
        model.addAttribute("slug", slug);
        model.addAttribute("projectId", projectId);
        model.addAttribute("mayEdit", runs.mayEdit(projectId));
        model.addAttribute("detail", detail);
        var history = results.history(projectId, runId, executionId);
        boolean mayReport = defects.mayReport(projectId);
        model.addAttribute("history", history);
        model.addAttribute("mayReport", mayReport);
        model.addAttribute("linkedDefects", defects.defectsOfResults(projectId,
                history.results().stream().map(r -> r.id()).toList()));
        model.addAttribute("linkChoices", mayReport ? defects.linkChoices(projectId) : List.of());
        model.addAttribute("form", form);
        model.addAttribute("outcomes", ResultOutcome.values());
        model.addAttribute("maxFiles", ResultService.MAX_FILES_PER_UPLOAD);
        return "runs/execution";
    }

    /** An empty file input still sends one nameless, empty part; that is "no file", not an empty file. */
    private static List<UploadedFile> uploads(List<MultipartFile> files) {
        if (files == null) {
            return List.of();
        }
        return files.stream()
                .filter(f -> !(f.isEmpty() && (f.getOriginalFilename() == null || f.getOriginalFilename().isBlank())))
                .map(f -> new UploadedFile(f.getOriginalFilename(), f)).toList();
    }

    private static String base(String slug, Long projectId, Long runId, Long executionId) {
        return "/o/" + slug + "/projects/" + projectId + "/runs/" + runId + "/executions/" + executionId;
    }
}
