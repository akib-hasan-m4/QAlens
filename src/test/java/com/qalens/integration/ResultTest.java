package com.qalens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qalens.domain.CaseOrigin;
import com.qalens.domain.CasePriority;
import com.qalens.domain.ExecutionStatus;
import com.qalens.domain.Organization;
import com.qalens.domain.Project;
import com.qalens.domain.ResultAttachment;
import com.qalens.domain.ResultOutcome;
import com.qalens.domain.TestCase;
import com.qalens.domain.TestCaseVersion;
import com.qalens.domain.TestExecution;
import com.qalens.domain.TestResult;
import com.qalens.domain.TestRun;
import com.qalens.domain.TestStep;
import com.qalens.domain.TestSuite;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.OrganizationRepository;
import com.qalens.repository.ProjectRepository;
import com.qalens.repository.ResultAttachmentRepository;
import com.qalens.repository.ResultRow;
import com.qalens.repository.RoleRepository;
import com.qalens.repository.TestCaseRepository;
import com.qalens.repository.TestCaseVersionRepository;
import com.qalens.repository.TestExecutionRepository;
import com.qalens.repository.TestResultRepository;
import com.qalens.repository.TestRunRepository;
import com.qalens.repository.TestSuiteRepository;
import com.qalens.repository.UserProjectRoleRepository;
import com.qalens.security.QalensUserDetails;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/**
 * Results and evidence (M8): role matrix, append-only history, the closed-run rule, project scoping, upload checks,
 * SHA-256 deduplication, safe downloads, the progress view, and spec rule 2 with a recorded result.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestContainer.class)
class ResultTest {

    private static final List<String> MAY_WRITE = List.of("ADMIN", "QA_LEAD", "TESTER");
    private static final Path EVIDENCE = Path.of(System.getProperty("java.io.tmpdir"),
            "qalens-evidence-test-" + UUID.randomUUID());
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H'};
    private static final int LIMIT = 64 * 1024;

    @DynamicPropertySource
    static void evidence(DynamicPropertyRegistry registry) {
        registry.add("qalens.evidence.dir", EVIDENCE::toString);
        registry.add("qalens.evidence.max-file-size", () -> LIMIT + "B");
    }

    @Autowired MockMvc mvc;
    @Autowired OrganizationRepository orgs;
    @Autowired AppUserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired RoleRepository roles;
    @Autowired UserProjectRoleRepository memberships;
    @Autowired TestSuiteRepository suites;
    @Autowired TestCaseRepository cases;
    @Autowired TestCaseVersionRepository versions;
    @Autowired TestRunRepository runs;
    @Autowired TestExecutionRepository executions;
    @Autowired TestResultRepository results;
    @Autowired ResultAttachmentRepository attachments;
    @Autowired PasswordEncoder encoder;

    private TestFixtures fx;
    private Organization acme;
    private Project project;
    private Project other;

    @BeforeEach
    void seed() {
        fx = new TestFixtures(orgs, users, projects, roles, memberships, encoder);
        acme = fx.org("acme");
        String tag = Long.toString(System.nanoTime() % 100_000_000L);
        project = fx.project(acme, "E" + tag);
        other = fx.project(acme, "F" + tag);
    }

    private QalensUserDetails as(String role) {
        var user = fx.user(acme, "result-" + role.toLowerCase() + "@acme.test");
        fx.grant(user, project, role);
        return fx.principal(user);
    }

    private String base() {
        return "/o/acme/projects/" + project.getId();
    }

    private TestCase newCase(Project in, String title) {
        Long author = as("ADMIN").getId();
        TestSuite suite = suites.save(new TestSuite(in.getId(), null, "Suite " + title, 0));
        TestCase tc = cases.save(new TestCase(suite.getId(), author));
        TestCaseVersion v = versions.save(new TestCaseVersion(tc.getId(), 1, title, "Signed in",
                List.of(new TestStep("Open " + title, "It opens")), CasePriority.MEDIUM, CaseOrigin.MANUAL, author));
        tc.pointTo(v);
        return cases.save(tc);
    }

    /** A run in the given project with one execution per case, built directly (run creation is RunTest's job). */
    private TestRun runOf(Project in, TestCase... picked) {
        TestRun run = runs.save(new TestRun(in.getId(), null, "Run " + System.nanoTime(), null, as("ADMIN").getId()));
        for (TestCase c : picked) {
            executions.save(new TestExecution(run.getId(), c.getId(), c.getCurrentVersionId()));
        }
        return run;
    }

    private TestExecution only(TestRun run) {
        List<TestExecution> found = executions.findAll().stream().filter(e -> e.getRunId().equals(run.getId())).toList();
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    private String executionUrl(TestRun run, TestExecution e) {
        return base() + "/runs/" + run.getId() + "/executions/" + e.getId();
    }

    private MockMultipartHttpServletRequestBuilder record(TestRun run, TestExecution e, QalensUserDetails p,
                                                         String outcome, MockMultipartFile... files) {
        var request = multipart(executionUrl(run, e) + "/result");
        for (MockMultipartFile f : files) {
            request.file(f);
        }
        if (outcome != null) {
            request.param("outcome", outcome);
        }
        request.with(user(p)).with(csrf());
        return request;
    }

    private static MockMultipartFile file(String name, String declaredType, byte[] bytes) {
        return new MockMultipartFile("files", name, declaredType, bytes);
    }

    private ExecutionStatus statusOf(TestExecution e) {
        return executions.findByIdAndRunId(e.getId(), e.getRunId()).orElseThrow().getStatus();
    }

    @Test
    void onlyAdminLeadAndTesterRecordResultsAndEveryRoleReadsThem() throws Exception {
        TestRun run = runOf(project, newCase(project, "Pay"));
        TestExecution e = only(run);
        for (String role : List.of("DEVELOPER", "VIEWER")) {
            mvc.perform(record(run, e, as(role), "PASS")).andExpect(status().isForbidden());
        }
        assertThat(results.findRows(e.getId())).isEmpty();
        mvc.perform(record(run, e, as("TESTER"), "PASS").with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());

        for (String role : MAY_WRITE) {
            mvc.perform(record(run, e, as(role), "BLOCKED").param("comment", "by " + role))
                    .andExpect(status().isFound())
                    .andExpect(flash().attribute("notice", "Result recorded."));
        }
        assertThat(results.findRows(e.getId())).hasSize(3);

        for (String role : List.of("DEVELOPER", "VIEWER")) {
            mvc.perform(get(executionUrl(run, e)).with(user(as(role))))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("by QA_LEAD")))
                    .andExpect(content().string(not(containsString("result-form"))));
        }
        mvc.perform(get(executionUrl(run, e)).with(user(as("TESTER"))))
                .andExpect(content().string(containsString("result-form")));
    }

    @Test
    void resultsAppendAndTheLatestSetsTheStatus() throws Exception {
        TestRun run = runOf(project, newCase(project, "Pay"));
        TestExecution e = only(run);
        var tester = as("TESTER");
        assertThat(statusOf(e)).isEqualTo(ExecutionStatus.UNTESTED);

        mvc.perform(record(run, e, tester, "FAIL").param("comment", "500 on submit").param("elapsedMinutes", "12"))
                .andExpect(status().isFound());
        assertThat(statusOf(e)).isEqualTo(ExecutionStatus.FAIL);
        mvc.perform(record(run, e, tester, "PASS")).andExpect(status().isFound());
        assertThat(statusOf(e)).isEqualTo(ExecutionStatus.PASS);

        List<ResultRow> rows = results.findRows(e.getId());
        assertThat(rows).extracting(ResultRow::getOutcome).containsExactly(ResultOutcome.PASS, ResultOutcome.FAIL);
        assertThat(rows.get(1).getComment()).isEqualTo("500 on submit");
        assertThat(rows.get(1).getElapsedMs()).isEqualTo(12 * 60_000L);
        assertThat(rows.get(0).getComment()).isNull();
        assertThat(rows.get(0).getExecutedByName()).isNotBlank();

        mvc.perform(get(executionUrl(run, e)).with(user(tester)))
                .andExpect(content().string(containsString("500 on submit")))
                .andExpect(content().string(containsString("12 min")))
                .andExpect(content().string(containsString("Latest")));
        mvc.perform(get(base() + "/runs/" + run.getId()).with(user(tester)))
                .andExpect(content().string(containsString("badge pass")));
    }

    @Test
    void invalidInputIsA400AndSavesNothing() throws Exception {
        TestRun run = runOf(project, newCase(project, "Pay"));
        TestExecution e = only(run);
        var tester = as("TESTER");
        mvc.perform(record(run, e, tester, null)).andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Pick an outcome")));
        mvc.perform(record(run, e, tester, "UNTESTED")).andExpect(status().isBadRequest());
        mvc.perform(record(run, e, tester, "PASSED")).andExpect(status().isBadRequest());
        mvc.perform(record(run, e, tester, "PASS").param("elapsedMinutes", "1441")).andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("at most 1440 minutes")));
        mvc.perform(record(run, e, tester, "PASS").param("elapsedMinutes", "-1")).andExpect(status().isBadRequest());
        mvc.perform(record(run, e, tester, "PASS").param("comment", "x".repeat(4001)))
                .andExpect(status().isBadRequest());
        assertThat(results.findRows(e.getId())).isEmpty();
        assertThat(statusOf(e)).isEqualTo(ExecutionStatus.UNTESTED);
    }

    @Test
    void aClosedRunTakesNoResultsOrEvidence() throws Exception {
        TestRun run = runOf(project, newCase(project, "Pay"));
        TestExecution e = only(run);
        var tester = as("TESTER");
        mvc.perform(record(run, e, tester, "PASS")).andExpect(status().isFound());
        Long resultId = results.findRows(e.getId()).get(0).getResultId();
        mvc.perform(post(base() + "/runs/" + run.getId() + "/close").with(user(tester)).with(csrf()))
                .andExpect(status().isFound());

        mvc.perform(record(run, e, tester, "FAIL")).andExpect(status().isConflict());
        mvc.perform(multipart(executionUrl(run, e) + "/results/" + resultId + "/attachments")
                        .file(file("a.png", "image/png", PNG)).with(user(tester)).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(results.findRows(e.getId())).hasSize(1);
        assertThat(statusOf(e)).isEqualTo(ExecutionStatus.PASS);
        mvc.perform(get(executionUrl(run, e)).with(user(tester)))
                .andExpect(content().string(not(containsString("result-form"))))
                .andExpect(content().string(containsString("run-closed-note")));
    }

    @Test
    void idsFromAnotherRunOrProjectAreNotFound() throws Exception {
        TestCase mine = newCase(project, "Mine");
        TestRun run = runOf(project, mine);
        TestRun second = runOf(project, newCase(project, "Second"));
        TestRun foreign = runOf(other, newCase(other, "Foreign"));
        TestExecution e = only(run);
        TestExecution inSecond = only(second);
        TestExecution inForeign = only(foreign);
        var tester = as("TESTER");

        // An execution of another run, or a run of another project, under this project's URL.
        mvc.perform(record(run, inSecond, tester, "PASS")).andExpect(status().isNotFound());
        mvc.perform(multipart(base() + "/runs/" + foreign.getId() + "/executions/" + inForeign.getId() + "/result")
                        .param("outcome", "PASS").with(user(tester)).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(results.findRows(inSecond.getId())).isEmpty();
        assertThat(results.findRows(inForeign.getId())).isEmpty();

        // A result and an attachment that exist, reached through the wrong execution.
        mvc.perform(record(run, e, tester, "PASS", file("a.png", "image/png", PNG))).andExpect(status().isFound());
        Long resultId = results.findRows(e.getId()).get(0).getResultId();
        Long attachmentId = attachments.findByResultIdInOrderByIdAsc(List.of(resultId)).get(0).getId();
        mvc.perform(get(executionUrl(second, inSecond) + "/results/" + resultId + "/attachments/" + attachmentId)
                .with(user(tester))).andExpect(status().isNotFound());
        mvc.perform(multipart(executionUrl(second, inSecond) + "/results/" + resultId + "/attachments")
                        .file(file("b.png", "image/png", PNG)).with(user(tester)).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get(executionUrl(run, e) + "/results/" + resultId + "/attachments/999999999")
                .with(user(tester))).andExpect(status().isNotFound());
    }

    /** Spec rule 2, end to end: a result recorded before the case changes still reads against the frozen version. */
    @Test
    void aRecordedResultKeepsPointingAtTheFrozenVersion() throws Exception {
        TestCase c = newCase(project, "Pay by card");
        TestRun run = runOf(project, c);
        TestExecution e = only(run);
        var tester = as("TESTER");
        mvc.perform(record(run, e, tester, "FAIL").param("comment", "Declined")).andExpect(status().isFound());

        mvc.perform(post(base() + "/cases/" + c.getId()).param("title", "Pay by card v2").param("priority", "HIGH")
                        .param("steps[0].action", "Changed action").param("steps[0].expected", "Changed result")
                        .with(user(tester)).with(csrf()))
                .andExpect(status().isFound());

        TestExecution reread = executions.findByIdAndRunId(e.getId(), run.getId()).orElseThrow();
        assertThat(reread.getCaseVersionId()).isEqualTo(c.getCurrentVersionId());
        assertThat(results.findRows(e.getId())).singleElement()
                .satisfies(r -> assertThat(r.getTitle()).isEqualTo("Pay by card"));
        mvc.perform(get(executionUrl(run, e)).with(user(as("VIEWER"))))
                .andExpect(content().string(containsString("Pinned to v1")))
                .andExpect(content().string(containsString("Open Pay by card")))
                .andExpect(content().string(containsString("Declined")))
                .andExpect(content().string(not(containsString("Changed action"))));
    }

    @Test
    void evidenceIsTypedByContentAndServedOnlyAsADownload() throws Exception {
        TestRun run = runOf(project, newCase(project, "Pay"));
        TestExecution e = only(run);
        var tester = as("TESTER");
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        mvc.perform(record(run, e, tester, "FAIL",
                        file("shot.png", "text/html", PNG),
                        file("page.html", "text/html", html),
                        file("../../server.log", "application/octet-stream", "line 1\n".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isFound())
                .andExpect(flash().attribute("notice", "Result recorded. 3 files attached."));

        Long resultId = results.findRows(e.getId()).get(0).getResultId();
        List<ResultAttachment> saved = attachments.findByResultIdInOrderByIdAsc(List.of(resultId));
        assertThat(saved).extracting(ResultAttachment::getFilename).containsExactly("shot.png", "page.html", "server.log");
        assertThat(saved).extracting(ResultAttachment::getContentType)
                .containsExactly("image/png", "text/plain", "text/plain");
        assertThat(saved.get(0).getSizeBytes()).isEqualTo(PNG.length);
        assertThat(saved.get(0).getStoragePath()).doesNotContain("shot").endsWith(saved.get(0).getSha256());

        String url = executionUrl(run, e) + "/results/" + resultId + "/attachments/";
        mvc.perform(get(url + saved.get(1).getId()).with(user(as("VIEWER"))))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/plain")))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Content-Disposition", containsString("page.html")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", containsString("sandbox")))
                .andExpect(content().bytes(html));
        mvc.perform(get(url + saved.get(0).getId()).with(user(as("DEVELOPER"))))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(content().bytes(PNG));
        mvc.perform(get(executionUrl(run, e)).with(user(tester)))
                .andExpect(content().string(containsString("shot.png")))
                .andExpect(content().string(containsString("image/png · 14 B")));
    }

    @Test
    void aBadFileRejectsTheWholeUpload() throws Exception {
        TestRun run = runOf(project, newCase(project, "Pay"));
        TestExecution e = only(run);
        var tester = as("TESTER");
        byte[] exe = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0};
        mvc.perform(record(run, e, tester, "FAIL", file("ok.png", "image/png", PNG),
                        file("tool.exe", "image/png", exe)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("tool.exe is not a file type QAlens accepts")));
        mvc.perform(record(run, e, tester, "FAIL", file("big.log", "text/plain", "a".repeat(LIMIT + 1).getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("big.log is larger than 64.0 KB")));
        mvc.perform(record(run, e, tester, "FAIL", file("empty.txt", "text/plain", new byte[0])))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("empty.txt is empty")));
        assertThat(results.findRows(e.getId())).isEmpty();
        assertThat(statusOf(e)).isEqualTo(ExecutionStatus.UNTESTED);
        try (var staged = Files.list(EVIDENCE.resolve("tmp"))) {
            assertThat(staged).isEmpty();
        }

        // An empty, nameless part is what a browser sends when no file was chosen: it is no file, not an error.
        mvc.perform(record(run, e, tester, "PASS", file("", "application/octet-stream", new byte[0])))
                .andExpect(status().isFound());
        assertThat(attachments.findByResultIdInOrderByIdAsc(List.of(results.findRows(e.getId()).get(0).getResultId())))
                .isEmpty();
    }

    @Test
    void identicalFilesAreStoredOnceAndNotAttachedTwiceToOneResult() throws Exception {
        TestRun run = runOf(project, newCase(project, "A"), newCase(project, "B"));
        List<TestExecution> both = executions.findAll().stream().filter(x -> x.getRunId().equals(run.getId())).toList();
        var tester = as("TESTER");
        byte[] log = ("unique " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);

        mvc.perform(record(run, both.get(0), tester, "FAIL", file("a.log", "text/plain", log),
                        file("copy.log", "text/plain", log)))
                .andExpect(flash().attribute("notice",
                        "Result recorded. 1 file attached. 1 file was already attached and was skipped."));
        mvc.perform(record(run, both.get(1), tester, "FAIL", file("b.log", "text/plain", log)))
                .andExpect(status().isFound());
        Long firstResult = results.findRows(both.get(0).getId()).get(0).getResultId();
        mvc.perform(multipart(executionUrl(run, both.get(0)) + "/results/" + firstResult + "/attachments")
                        .file(file("again.log", "text/plain", log)).with(user(tester)).with(csrf()))
                .andExpect(flash().attribute("notice", "Evidence added. 1 file was already attached and was skipped."));

        List<ResultAttachment> all = attachments.findByResultIdInOrderByIdAsc(List.of(firstResult,
                results.findRows(both.get(1).getId()).get(0).getResultId()));
        assertThat(all).hasSize(2);
        assertThat(all).extracting(ResultAttachment::getStoragePath).containsOnly(all.get(0).getStoragePath());
        assertThat(EVIDENCE.resolve(all.get(0).getStoragePath())).exists().hasBinaryContent(log);
    }

    @Test
    void evidenceCanBeAddedToAnEarlierResult() throws Exception {
        TestRun run = runOf(project, newCase(project, "Pay"));
        TestExecution e = only(run);
        var tester = as("TESTER");
        mvc.perform(record(run, e, tester, "FAIL")).andExpect(status().isFound());
        Long resultId = results.findRows(e.getId()).get(0).getResultId();
        String attach = executionUrl(run, e) + "/results/" + resultId + "/attachments";

        mvc.perform(multipart(attach).file(file("a.png", "image/png", PNG)).with(user(as("VIEWER"))).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(multipart(attach).with(user(tester)).with(csrf()))
                .andExpect(flash().attribute("error", "Choose at least one file to attach."));
        mvc.perform(multipart(attach).file(file("a.png", "image/png", PNG)).with(user(tester)).with(csrf()))
                .andExpect(status().isFound())
                .andExpect(flash().attribute("notice", "Evidence added. 1 file attached."));
        assertThat(attachments.countByResultId(resultId)).isEqualTo(1);
        TestResult unchanged = results.findByIdAndExecutionId(resultId, e.getId()).orElseThrow();
        assertThat(unchanged.getOutcome()).isEqualTo(ResultOutcome.FAIL);
    }

    @Test
    void theProgressViewBreaksTheRunDownByAssignee() throws Exception {
        TestRun run = runOf(project, newCase(project, "A"), newCase(project, "B"), newCase(project, "C"));
        List<TestExecution> all = executions.findAll().stream().filter(x -> x.getRunId().equals(run.getId())).toList();
        var tester = as("TESTER");
        mvc.perform(post(base() + "/runs/" + run.getId() + "/assign")
                        .param("executionIds", all.get(0).getId().toString(), all.get(1).getId().toString())
                        .param("assigneeId", tester.getId().toString()).with(user(tester)).with(csrf()))
                .andExpect(status().isFound());
        mvc.perform(record(run, all.get(0), tester, "PASS").param("elapsedMinutes", "30"))
                .andExpect(status().isFound())
                .andExpect(flash().attribute("notice", "Result recorded."));
        mvc.perform(record(run, all.get(1), tester, "FAIL").param("elapsedMinutes", "45"))
                .andExpect(status().isFound());

        mvc.perform(get(executionUrl(run, all.get(0))).with(user(tester)))
                .andExpect(content().string(containsString("/executions/" + all.get(2).getId() + "\"")))
                .andExpect(content().string(containsString("next-untested")));

        mvc.perform(get(base() + "/runs/" + run.getId() + "/progress").with(user(as("VIEWER"))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("2 results recorded")))
                .andExpect(content().string(containsString("1 h 15 min")))
                .andExpect(content().string(containsString("2 of 3 tested")))
                .andExpect(content().string(containsString("2 of 2")))
                .andExpect(content().string(containsString("Unassigned")))
                .andExpect(content().string(containsString("0 of 1")));
        mvc.perform(get(base() + "/runs/" + foreignRunId() + "/progress").with(user(tester)))
                .andExpect(status().isNotFound());
    }

    private Long foreignRunId() {
        return runOf(other, newCase(other, "Foreign")).getId();
    }

    @Test
    void hostileTextIsEscaped() throws Exception {
        TestRun run = runOf(project, newCase(project, "Pay"));
        TestExecution e = only(run);
        var tester = as("TESTER");
        mvc.perform(record(run, e, tester, "FAIL", file("<img src=x onerror=alert(1)>.log", "text/plain",
                        "x".getBytes(StandardCharsets.UTF_8)))
                        .param("comment", "<script>alert(1)</script>"))
                .andExpect(status().isFound());
        mvc.perform(get(executionUrl(run, e)).with(user(tester)))
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert"))))
                .andExpect(content().string(not(containsString("<img src=x"))));
    }
}
