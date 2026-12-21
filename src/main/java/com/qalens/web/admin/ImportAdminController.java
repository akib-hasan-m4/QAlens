package com.qalens.web.admin;

import com.qalens.service.dataimport.ImportHistoryService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

/** Read-only history of dataset imports. Imports themselves run from the command line (ingest profile). */
@Controller
@RequestMapping("/o/{slug}/admin/imports")
public class ImportAdminController {

    private final ImportHistoryService imports;

    public ImportAdminController(ImportHistoryService imports) {
        this.imports = imports;
    }

    @GetMapping
    String list(@PathVariable String slug, Model model) {
        model.addAttribute("slug", slug);
        model.addAttribute("runs", imports.list());
        return "admin-imports";
    }
}
