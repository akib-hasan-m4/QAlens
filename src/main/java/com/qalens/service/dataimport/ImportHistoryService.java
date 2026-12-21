package com.qalens.service.dataimport;

import com.qalens.domain.ImportDetails;
import com.qalens.domain.ImportRun;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.ImportRunRepository;
import com.qalens.security.ProjectAccess;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Organisation admins see the imports into their organisation; nobody else sees any. */
@Service
public class ImportHistoryService {

    private static final Map<String, String> LABELS = Map.of(
            "gitbugs", "GitBugs",
            "msr2013", "Eclipse & Mozilla (MSR 2013)",
            "pure", "PURE requirements");

    private final ImportRunRepository runs;
    private final AppUserRepository users;

    public ImportHistoryService(ImportRunRepository runs, AppUserRepository users) {
        this.runs = runs;
        this.users = users;
    }

    @PreAuthorize("@orgAccess.isAdmin()")
    @Transactional(readOnly = true)
    public List<ImportRunView> list() {
        Long orgId = ProjectAccess.currentUser().getOrgId();
        return runs.findTop50ByOrgIdOrderByIdDesc(orgId).stream().map(this::view).toList();
    }

    private ImportRunView view(ImportRun r) {
        Long seconds = r.getFinishedAt() == null ? null
                : Duration.between(r.getStartedAt(), r.getFinishedAt()).toSeconds();
        String by = r.getStartedBy() == null ? "—" : users.findDisplayNameById(r.getStartedBy()).orElse("—");
        return new ImportRunView(r.getId(), r.getSource(), LABELS.getOrDefault(r.getSource(), r.getSource()),
                r.getLocation(), by, r.getStatus(), r.getRowsRead(), r.getCreated(), r.getSkipped(),
                r.getRejected(), sorted(r.getDetails()), r.getError(), r.getStartedAt(), seconds);
    }

    /** jsonb does not keep key order: show the biggest counts first. */
    private static ImportDetails sorted(ImportDetails d) {
        if (d == null) {
            return null;
        }
        return new ImportDetails(d.projects(), byCount(d.mappings()), byCount(d.rejected()), byCount(d.warnings()),
                d.notes());
    }

    private static Map<String, Integer> byCount(Map<String, Integer> counts) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (counts != null) {
            counts.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                            .thenComparing(Map.Entry.comparingByKey()))
                    .forEach(e -> out.put(e.getKey(), e.getValue()));
        }
        return out;
    }
}
