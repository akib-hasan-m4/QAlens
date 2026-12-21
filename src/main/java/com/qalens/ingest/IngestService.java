package com.qalens.ingest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qalens.domain.AppUser;
import com.qalens.domain.ImportDetails;
import com.qalens.domain.ImportDetails.ProjectResult;
import com.qalens.domain.Organization;
import com.qalens.ingest.source.DatasetReader;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.OrganizationRepository;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs one import from start to finish: check the request, record the run, read the source, write each project in
 * its own transaction, then record the counts. A failure marks the run FAILED with the reason; projects written
 * before the failure stay, and a re-run skips them.
 *
 * <p>Imported rows need a reporter, so each organisation gets one inactive "Dataset import" account. It cannot sign
 * in (inactive, with a random password nobody knows) and makes clear in every history entry where a row came from.
 */
@Service
public class IngestService {

    private static final Logger log = LoggerFactory.getLogger(IngestService.class);
    /** Command-line names; "eclipse" and "mozilla" are the same reader pointed at a different folder. */
    private static final Map<String, String> ALIASES = Map.of("eclipse", "msr2013", "mozilla", "msr2013");

    private final Map<String, DatasetReader> readers;
    private final ImportWriter writer;
    private final JdbcTemplate jdbc;
    private final OrganizationRepository orgs;
    private final AppUserRepository users;
    private final PasswordEncoder encoder;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    public IngestService(List<DatasetReader> readers, ImportWriter writer, JdbcTemplate jdbc,
                         OrganizationRepository orgs, AppUserRepository users, PasswordEncoder encoder,
                         ObjectMapper json, TransactionTemplate tx) {
        this.readers = readers.stream().collect(Collectors.toMap(DatasetReader::source, Function.identity()));
        this.writer = writer;
        this.jdbc = jdbc;
        this.orgs = orgs;
        this.users = users;
        this.encoder = encoder;
        this.json = json;
        this.tx = tx;
    }

    public List<String> sources() {
        List<String> names = new ArrayList<>(readers.keySet());
        names.addAll(ALIASES.keySet());
        names.sort(null);
        return names;
    }

    public IngestOutcome run(IngestRequest request) {
        String name = request.source() == null ? "" : request.source().trim().toLowerCase(Locale.ROOT);
        DatasetReader reader = readers.get(ALIASES.getOrDefault(name, name));
        if (reader == null) {
            throw new IngestException("Unknown source '" + request.source() + "'. Known: " + sources());
        }
        Organization org = orgs.findBySlug(request.orgSlug() == null ? "" : request.orgSlug())
                .orElseThrow(() -> new IngestException("No organisation with slug '" + request.orgSlug() + "'"));
        AppUser owner = users.findByEmailIgnoreCase(request.ownerEmail() == null ? "" : request.ownerEmail())
                .filter(u -> u.getOrg().getId().equals(org.getId()) && u.isActive())
                .orElseThrow(() -> new IngestException("The owner must be an active user of '" + org.getSlug() + "'"));
        long importer = importAccount(org);

        long started = System.currentTimeMillis();
        long runId = jdbc.queryForObject("insert into import_run (org_id, source, location, started_by) "
                + "values (?, ?, ?, ?) returning id", Long.class, org.getId(), reader.source(),
                request.location().toString(), owner.getId());
        try {
            log.info("Import {}: reading {} from {}", runId, reader.source(), request.location());
            Dataset dataset = reader.read(request.location(), request.options());
            List<ProjectResult> results = new ArrayList<>();
            for (DatasetProject project : dataset.projects()) {
                log.info("Import {}: writing {} ({} defects, {} requirements, {} pairs)", runId, project.name(),
                        project.defects().size(), project.requirements().size(), project.pairs().size());
                results.add(writer.write(org.getId(), owner.getId(), importer, project));
            }
            ReadStats stats = dataset.stats();
            ImportDetails details = new ImportDetails(results, stats.mappings(), stats.rejected(), stats.warnings(),
                    stats.notes());
            int created = results.stream().mapToInt(r -> r.defectsCreated() + r.requirementsCreated()).sum();
            int skipped = results.stream().mapToInt(r -> r.defectsSkipped() + r.requirementsSkipped()).sum();
            jdbc.update("update import_run set status = 'SUCCEEDED', rows_read = ?, created = ?, skipped = ?, "
                    + "rejected = ?, details = ?::jsonb, finished_at = now() where id = ?",
                    stats.rowsRead(), created, skipped, stats.rejectedCount(), toJson(details), runId);
            return new IngestOutcome(runId, reader.source(), stats.rowsRead(), created, skipped,
                    stats.rejectedCount(), System.currentTimeMillis() - started, details);
        } catch (RuntimeException e) {
            jdbc.update("update import_run set status = 'FAILED', error = ?, finished_at = now() where id = ?",
                    String.valueOf(e.getMessage()), runId);
            throw e;
        }
    }

    /** The organisation's import account, created on first use. */
    private long importAccount(Organization org) {
        String email = "dataset-import@" + org.getSlug() + ".invalid";
        return tx.execute(s -> users.findByEmailIgnoreCase(email).map(AppUser::getId).orElseGet(() -> {
            byte[] secret = new byte[32];
            new SecureRandom().nextBytes(secret);
            String unknowable = encoder.encode(Base64.getEncoder().encodeToString(secret));
            return users.save(new AppUser(org, email, "Dataset import", unknowable, false)).getId();
        }));
    }

    private String toJson(ImportDetails details) {
        try {
            return json.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            throw new IngestException("Cannot record the import report", e);
        }
    }
}
