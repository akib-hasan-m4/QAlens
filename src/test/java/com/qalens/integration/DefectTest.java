package com.qalens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qalens.domain.CaseOrigin;
import com.qalens.domain.CasePriority;
import com.qalens.domain.Defect;
import com.qalens.domain.DefectStatus;
import com.qalens.domain.Organization;
import com.qalens.domain.Project;
import com.qalens.domain.ResultOutcome;
import com.qalens.domain.TestCase;
import com.qalens.domain.TestCaseVersion;
import com.qalens.domain.TestExecution;
import com.qalens.domain.TestResult;
import com.qalens.domain.TestRun;
import com.qalens.domain.TestStep;
import com.qalens.domain.TestSuite;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.DefectRepository;
import com.qalens.repository.DefectTransitionRepository;
import com.qalens.repository.OrganizationRepository;
import com.qalens.repository.ProjectRepository;
import com.qalens.repository.ResultDefectRepository;
import com.qalens.repository.RoleRepository;
import com.qalens.repository.TestCaseRepository;
import com.qalens.repository.TestCaseVersionRepository;
import com.qalens.repository.TestExecutionRepository;
import com.qalens.repository.TestResultRepository;
import com.qalens.repository.TestRunRepository;
import com.qalens.repository.TestSuiteRepository;
import com.qalens.repository.UserProjectRoleRepository;
import com.qalens.security.QalensUserDetails;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Defects (M9): who may file, the lifecycle with its role split and 409s (spec rule 3), duplicates, links from
 * failing results, the list filter, project scoping and escaping.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestContainer.class)
class DefectTest {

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
    @Autowired DefectRepository defects;
    @Autowired DefectTransitionRepository transitions;
    @Autowired ResultDefectRepository links;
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
        project = fx.project(acme, "G" + tag);
        other = fx.project(acme, "H" + tag);
    }

    private QalensUserDetails as(String role) {
        var user = fx.user(acme, "defect-" + role.toLowerCase() + "@acme.test");
        fx.grant(user, project, role);
        return fx.principal(user);
    }

    private String base() {
        return "/o/acme/projects/" + project.getId();
    }

    private MockHttpServletRequestBuilder file(QalensUserDetails p, String title) {
        return post(base() + "/defects").param("title", title).param("severity", "HIGH").param("priority", "MEDIUM")
                .with(user(p)).with(csrf());
    }

    private Defect filed(String title) throws Exception {
        mvc.perform(file(as("TESTER"), title)).andExpect(status().isFound());
        return newest();
    }

    private Defect newest() {
        return defects.findAll().stream().filter(d -> d.getProjectId().equals(project.getId()))
                .max((a, b) -> Long.compare(a.getId(), b.getId())).orElseThrow();
    }

    private Defect reload(Defect d) {
        return defects.findByIdAndProjectId(d.getId(), d.getProjectId()).orElseThrow();
    }

    private MockHttpServletRequestBuilder move(QalensUserDetails p, Defect d, DefectStatus from, DefectStatus to) {
        return post(base() + "/defects/" + d.getId() + "/transition").param("from", from.name())
                .param("to", to.name()).with(user(p)).with(csrf());
    }

    /** A result in a run of the given project; built directly, since recording results is ResultTest's job. */
    private TestResult resultIn(Project in, ResultOutcome outcome, String caseTitle) {
        Long author = as("ADMIN").getId();
        TestSuite suite = suites.save(new TestSuite(in.getId(), null, "S " + System.nanoTime(), 0));
        TestCase tc = cases.save(new TestCase(suite.getId(), author));
        TestCaseVersion v = versions.save(new TestCaseVersion(tc.getId(), 1, caseTitle, null,
                List.of(new TestStep("Enter card 01/23", "Card has expired")), CasePriority.HIGH, CaseOrigin.MANUAL,
                author));
        tc.pointTo(v);
        cases.save(tc);
        TestRun run = runs.save(new TestRun(in.getId(), null, "Nightly", "2.5.0", author));
        TestExecution e = executions.save(new TestExecution(run.getId(), tc.getId(), v.getId()));
        return results.save(new TestResult(e.getId(), outcome, "Got HTTP 500", null, author));
    }

    private String executionUrl(TestResult r) {
        TestExecution e = executions.findAll().stream().filter(x -> x.getId().equals(r.getExecutionId()))
                .findFirst().orElseThrow();
        return base() + "/runs/" + e.getRunId() + "/executions/" + e.getId();
    }

    @Test
    void everyoneButViewersFilesDefectsAndEveryoneReadsThem() throws Exception {
        mvc.perform(file(as("VIEWER"), "Viewer bug")).andExpect(status().isForbidden());
        for (String role : List.of("ADMIN", "QA_LEAD", "TESTER", "DEVELOPER")) {
            mvc.perform(file(as(role), "Bug by " + role)).andExpect(status().isFound())
                    .andExpect(flash().attribute("notice", "Defect filed."));
        }
        Defect d = newest();
        assertThat(d.getStatus()).isEqualTo(DefectStatus.NEW);
        assertThat(d.getReporterId()).isEqualTo(as("DEVELOPER").getId());

        var viewer = user(as("VIEWER"));
        mvc.perform(get(base() + "/defects").with(viewer)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Bug by QA_LEAD")))
                .andExpect(content().string(not(containsString("new-defect"))));
        mvc.perform(get(base() + "/defects/" + d.getId()).with(viewer)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Bug by DEVELOPER")))
                .andExpect(content().string(not(containsString("edit-defect"))))
                .andExpect(content().string(not(containsString("move-"))));
        mvc.perform(get(base() + "/defects/new").with(viewer)).andExpect(status().isOk());
    }

    @Test
    void invalidInputIsA400AndFilesNothing() throws Exception {
        var tester = as("TESTER");
        long before = defects.count();
        mvc.perform(file(tester, "  ")).andExpect(status().isBadRequest());
        mvc.perform(file(tester, "two\nlines")).andExpect(status().isBadRequest());
        mvc.perform(post(base() + "/defects").param("title", "No severity").param("priority", "LOW")
                .with(user(tester)).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(post(base() + "/defects").param("title", "Bad severity").param("severity", "BLOCKER")
                .param("priority", "LOW").with(user(tester)).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(file(tester, "Viewer assignee").param("assigneeId", as("VIEWER").getId().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("not viewers")));
        var outsider = fx.user(acme, "defect-outsider@acme.test");
        fx.grant(outsider, other, "DEVELOPER");
        mvc.perform(file(tester, "Outsider assignee").param("assigneeId", outsider.getId().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("must be a member of this project")));
        assertThat(defects.count()).isEqualTo(before);
    }

    @Test
    void theFullLifecycleNeedsBothTheFixerAndTheTester() throws Exception {
        Defect d = filed("Expired card returns 500");
        var lead = as("QA_LEAD");
        var dev = as("DEVELOPER");
        var tester = as("TESTER");

        mvc.perform(move(lead, d, DefectStatus.NEW, DefectStatus.TRIAGED).param("comment", "Repro confirmed"))
                .andExpect(status().isFound()).andExpect(flash().attribute("notice", "Moved to Triaged."));
        mvc.perform(move(dev, d, DefectStatus.TRIAGED, DefectStatus.IN_PROGRESS)).andExpect(status().isFound());
        mvc.perform(move(dev, d, DefectStatus.IN_PROGRESS, DefectStatus.RESOLVED)).andExpect(status().isFound());
        // The developer who fixed it cannot also verify it.
        mvc.perform(move(dev, d, DefectStatus.RESOLVED, DefectStatus.VERIFIED)).andExpect(status().isForbidden());
        mvc.perform(move(tester, d, DefectStatus.RESOLVED, DefectStatus.VERIFIED)).andExpect(status().isFound());
        mvc.perform(move(tester, d, DefectStatus.VERIFIED, DefectStatus.CLOSED)).andExpect(status().isForbidden());
        mvc.perform(move(lead, d, DefectStatus.VERIFIED, DefectStatus.CLOSED)).andExpect(status().isFound());
        assertThat(reload(d).getStatus()).isEqualTo(DefectStatus.CLOSED);
        mvc.perform(move(lead, d, DefectStatus.CLOSED, DefectStatus.IN_PROGRESS).param("comment", "Regressed"))
                .andExpect(status().isFound());
        assertThat(reload(d).getStatus()).isEqualTo(DefectStatus.IN_PROGRESS);

        assertThat(transitions.findHistory(d.getId())).extracting(h -> h.getFromStatus() + ">" + h.getToStatus())
                .containsExactly("NEW>TRIAGED", "TRIAGED>IN_PROGRESS", "IN_PROGRESS>RESOLVED", "RESOLVED>VERIFIED",
                        "VERIFIED>CLOSED", "CLOSED>IN_PROGRESS");
        mvc.perform(get(base() + "/defects/" + d.getId()).with(user(tester)))
                .andExpect(content().string(containsString("Repro confirmed")))
                .andExpect(content().string(containsString("Resolved → Verified")))
                .andExpect(content().string(containsString("Regressed")));
    }

    @Test
    void roleLimitsAre403AndChangeNothing() throws Exception {
        Defect d = filed("Role limits");
        mvc.perform(move(as("TESTER"), d, DefectStatus.NEW, DefectStatus.TRIAGED)).andExpect(status().isForbidden());
        mvc.perform(move(as("DEVELOPER"), d, DefectStatus.NEW, DefectStatus.TRIAGED)).andExpect(status().isForbidden());
        mvc.perform(move(as("VIEWER"), d, DefectStatus.NEW, DefectStatus.TRIAGED)).andExpect(status().isForbidden());
        mvc.perform(move(as("ADMIN"), d, DefectStatus.NEW, DefectStatus.TRIAGED)).andExpect(status().isFound());
        // A tester may not reject; a developer may.
        mvc.perform(move(as("TESTER"), d, DefectStatus.TRIAGED, DefectStatus.REJECTED)).andExpect(status().isForbidden());
        assertThat(reload(d).getStatus()).isEqualTo(DefectStatus.TRIAGED);
        mvc.perform(move(as("DEVELOPER"), d, DefectStatus.TRIAGED, DefectStatus.REJECTED)).andExpect(status().isFound());
        assertThat(reload(d).getStatus()).isEqualTo(DefectStatus.REJECTED);
        assertThat(transitions.findHistory(d.getId())).hasSize(2);

        // The page offers only the moves the caller may make.
        Defect fresh = filed("Offered moves");
        mvc.perform(get(base() + "/defects/" + fresh.getId()).with(user(as("TESTER"))))
                .andExpect(content().string(containsString("move-DUPLICATE")))
                .andExpect(content().string(not(containsString("move-TRIAGED"))));
        mvc.perform(get(base() + "/defects/" + fresh.getId()).with(user(as("QA_LEAD"))))
                .andExpect(content().string(containsString("move-TRIAGED")));
    }

    @Test
    void illegalAndStaleMovesAre409AndChangeNothing() throws Exception {
        Defect d = filed("Illegal moves");
        var lead = as("QA_LEAD");
        mvc.perform(move(lead, d, DefectStatus.NEW, DefectStatus.RESOLVED)).andExpect(status().isConflict());
        mvc.perform(move(lead, d, DefectStatus.NEW, DefectStatus.CLOSED)).andExpect(status().isConflict());
        mvc.perform(move(lead, d, DefectStatus.NEW, DefectStatus.NEW)).andExpect(status().isConflict());
        // A page opened before someone else moved the defect.
        mvc.perform(move(lead, d, DefectStatus.TRIAGED, DefectStatus.IN_PROGRESS)).andExpect(status().isConflict());
        mvc.perform(move(lead, d, DefectStatus.NEW, DefectStatus.TRIAGED)).andExpect(status().isFound());
        mvc.perform(move(lead, d, DefectStatus.NEW, DefectStatus.TRIAGED)).andExpect(status().isConflict());
        mvc.perform(move(as("DEVELOPER"), d, DefectStatus.TRIAGED, DefectStatus.REJECTED)).andExpect(status().isFound());
        // Rejected is final.
        mvc.perform(move(lead, d, DefectStatus.REJECTED, DefectStatus.IN_PROGRESS)).andExpect(status().isConflict());
        mvc.perform(post(base() + "/defects/" + d.getId() + "/transition").param("from", "REJECTED")
                .param("to", "FIXED").with(user(lead)).with(csrf())).andExpect(status().isBadRequest());
        assertThat(reload(d).getStatus()).isEqualTo(DefectStatus.REJECTED);
        assertThat(transitions.findHistory(d.getId())).hasSize(2);
    }

    @Test
    void duplicatesPointAtTheOriginalInTheSameProject() throws Exception {
        Defect a = filed("Original");
        Defect b = filed("Second report");
        Defect c = filed("Third report");
        var tester = as("TESTER");
        String bMove = base() + "/defects/" + b.getId() + "/transition";

        mvc.perform(move(tester, b, DefectStatus.NEW, DefectStatus.DUPLICATE))
                .andExpect(flash().attribute("error", "Give the number of the defect this one duplicates."));
        mvc.perform(move(tester, b, DefectStatus.NEW, DefectStatus.DUPLICATE).param("duplicateOfId", b.getId().toString()))
                .andExpect(flash().attribute("error", "A defect cannot be a duplicate of itself."));
        mvc.perform(post(base() + "/defects").param("title", "x").with(user(tester)).with(csrf()));
        Defect foreign = defects.save(foreignDefect());
        mvc.perform(move(tester, b, DefectStatus.NEW, DefectStatus.DUPLICATE).param("duplicateOfId", foreign.getId().toString()))
                .andExpect(flash().attribute("error", "There is no defect D" + foreign.getId() + " in this project."));
        assertThat(reload(b).getStatus()).isEqualTo(DefectStatus.NEW);

        mvc.perform(move(tester, b, DefectStatus.NEW, DefectStatus.DUPLICATE).param("duplicateOfId", a.getId().toString()))
                .andExpect(status().isFound());
        assertThat(reload(b).getDuplicateOfId()).isEqualTo(a.getId());
        // Naming a duplicate resolves to its original.
        mvc.perform(move(tester, c, DefectStatus.NEW, DefectStatus.DUPLICATE).param("duplicateOfId", b.getId().toString()))
                .andExpect(status().isFound());
        assertThat(reload(c).getDuplicateOfId()).isEqualTo(a.getId());
        // A cannot now become a duplicate of one of its own duplicates.
        mvc.perform(move(tester, a, DefectStatus.NEW, DefectStatus.DUPLICATE).param("duplicateOfId", c.getId().toString()))
                .andExpect(flash().attribute("error", "D" + c.getId()
                        + " is already a duplicate of this defect, so this one cannot be its duplicate."));
        assertThat(reload(a).getStatus()).isEqualTo(DefectStatus.NEW);

        mvc.perform(get(base() + "/defects/" + a.getId()).with(user(tester)))
                .andExpect(content().string(containsString("Duplicates of this defect")))
                .andExpect(content().string(containsString("Second report")))
                .andExpect(content().string(containsString("Third report")));
        mvc.perform(get(base() + "/defects/" + c.getId()).with(user(tester)))
                .andExpect(content().string(containsString("Duplicate of")))
                .andExpect(content().string(containsString("This defect is done.")));
        assertThat(bMove).isNotBlank();
    }

    private Defect foreignDefect() {
        Defect d = new Defect(other.getId(), as("ADMIN").getId());
        d.edit("Elsewhere", null, com.qalens.domain.DefectSeverity.LOW, com.qalens.domain.DefectPriority.LOW, null,
                null, null);
        return d;
    }

    @Test
    void aFailingResultPrefillsTheFormAndIsLinked() throws Exception {
        TestResult failed = resultIn(project, ResultOutcome.FAIL, "Pay with expired card");
        var tester = as("TESTER");
        mvc.perform(get(base() + "/defects/new").param("resultId", failed.getId().toString()).with(user(tester)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Pay with expired card fails")))
                .andExpect(content().string(containsString("Got HTTP 500")))
                .andExpect(content().string(containsString("1. Enter card 01/23 (expected: Card has expired)")))
                .andExpect(content().string(containsString("Linked from result")));

        mvc.perform(file(tester, "Expired card 500").param("resultId", failed.getId().toString()))
                .andExpect(status().isFound())
                .andExpect(flash().attribute("notice", "Defect filed and linked to the result."));
        Defect d = newest();
        assertThat(links.existsByIdResultIdAndIdDefectId(failed.getId(), d.getId())).isTrue();

        mvc.perform(get(executionUrl(failed)).with(user(as("VIEWER"))))
                .andExpect(content().string(containsString("D" + d.getId() + " Expired card 500")))
                .andExpect(content().string(not(containsString("log-defect-"))));
        mvc.perform(get(base() + "/defects/" + d.getId()).with(user(as("VIEWER"))))
                .andExpect(content().string(containsString("Nightly (2.5.0)")))
                .andExpect(content().string(containsString("Pay with expired card")));

        TestResult passed = resultIn(project, ResultOutcome.PASS, "Pay with valid card");
        mvc.perform(get(base() + "/defects/new").param("resultId", passed.getId().toString()).with(user(tester)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Only failed or blocked results")));
        mvc.perform(file(tester, "From a pass").param("resultId", passed.getId().toString()))
                .andExpect(status().isBadRequest());
        TestResult elsewhere = resultIn(other, ResultOutcome.FAIL, "Other project case");
        mvc.perform(get(base() + "/defects/new").param("resultId", elsewhere.getId().toString()).with(user(tester)))
                .andExpect(status().isNotFound());
        mvc.perform(file(tester, "From elsewhere").param("resultId", elsewhere.getId().toString()))
                .andExpect(status().isNotFound());
        assertThat(newest().getId()).isEqualTo(d.getId());
    }

    @Test
    void resultsLinkToExistingDefectsAndCanBeUnlinked() throws Exception {
        Defect d = filed("Known bug");
        TestResult blocked = resultIn(project, ResultOutcome.BLOCKED, "Blocked case");
        String linkUrl = executionUrl(blocked) + "/results/" + blocked.getId() + "/defects";
        var dev = as("DEVELOPER");

        mvc.perform(post(linkUrl).param("defectId", d.getId().toString()).with(user(as("VIEWER"))).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(linkUrl).param("defectId", d.getId().toString()).with(user(dev)).with(csrf()))
                .andExpect(flash().attribute("notice", "Linked to D" + d.getId() + "."));
        mvc.perform(post(linkUrl).param("defectId", d.getId().toString()).with(user(dev)).with(csrf()))
                .andExpect(flash().attribute("notice", "That defect was already linked to this result."));
        assertThat(links.findResultsOf(project.getId(), d.getId())).hasSize(1);

        TestResult passed = resultIn(project, ResultOutcome.PASS, "Passing case");
        mvc.perform(post(executionUrl(passed) + "/results/" + passed.getId() + "/defects")
                        .param("defectId", d.getId().toString()).with(user(dev)).with(csrf()))
                .andExpect(flash().attribute("error", "Only failed or blocked results can be linked to a defect."));
        // The result reached through another execution's URL, and a defect from another project.
        mvc.perform(post(executionUrl(passed) + "/results/" + blocked.getId() + "/defects")
                .param("defectId", d.getId().toString()).with(user(dev)).with(csrf())).andExpect(status().isNotFound());
        Defect foreign = defects.save(foreignDefect());
        mvc.perform(post(linkUrl).param("defectId", foreign.getId().toString()).with(user(dev)).with(csrf()))
                .andExpect(status().isNotFound());

        String unlink = base() + "/defects/" + d.getId() + "/links/" + blocked.getId() + "/remove";
        mvc.perform(post(unlink).with(user(as("VIEWER"))).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post(unlink).with(user(dev)).with(csrf())).andExpect(status().isFound());
        assertThat(links.findResultsOf(project.getId(), d.getId())).isEmpty();
        mvc.perform(post(unlink).with(user(dev)).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void theListFiltersByStatusSearchAndAssignee() throws Exception {
        var lead = as("QA_LEAD");
        var dev = as("DEVELOPER");
        mvc.perform(file(lead, "Checkout 100% broken").param("component", "Payments")
                .param("assigneeId", dev.getId().toString())).andExpect(status().isFound());
        Defect open = newest();
        Defect done = filed("Old login bug");
        mvc.perform(move(lead, done, DefectStatus.NEW, DefectStatus.TRIAGED));
        mvc.perform(move(dev, done, DefectStatus.TRIAGED, DefectStatus.REJECTED)).andExpect(status().isFound());

        String list = base() + "/defects";
        mvc.perform(get(list).with(user(lead)))
                .andExpect(content().string(containsString("Checkout 100% broken")))
                .andExpect(content().string(not(containsString("Old login bug"))));
        mvc.perform(get(list).param("status", "all").with(user(lead)))
                .andExpect(content().string(containsString("Old login bug")));
        mvc.perform(get(list).param("status", "REJECTED").with(user(lead)))
                .andExpect(content().string(containsString("Old login bug")))
                .andExpect(content().string(not(containsString("Checkout 100% broken"))));
        mvc.perform(get(list).param("status", "x' or 1=1--").with(user(lead))).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Old login bug"))));
        mvc.perform(get(list).param("q", "100%").with(user(lead)))
                .andExpect(content().string(containsString("Checkout 100% broken")));
        mvc.perform(get(list).param("q", "payments").with(user(lead)))
                .andExpect(content().string(containsString("Checkout 100% broken")));
        mvc.perform(get(list).param("q", "%_").with(user(lead)))
                .andExpect(content().string(containsString("No defects match")));
        mvc.perform(get(list).param("mine", "true").with(user(dev)))
                .andExpect(content().string(containsString("Checkout 100% broken")));
        mvc.perform(get(list).param("mine", "true").with(user(lead)))
                .andExpect(content().string(containsString("No defects match")));
        assertThat(open.getAssigneeId()).isEqualTo(dev.getId());
    }

    @Test
    void editingChangesDetailsButNeverTheStatus() throws Exception {
        Defect d = filed("Typo in title");
        mvc.perform(post(base() + "/defects/" + d.getId()).param("title", "Fixed title").param("severity", "CRITICAL")
                        .param("priority", "URGENT").param("status", "CLOSED").param("externalRef", "JIRA-42")
                        .with(user(as("DEVELOPER"))).with(csrf()))
                .andExpect(status().isFound());
        Defect saved = reload(d);
        assertThat(saved.getTitle()).isEqualTo("Fixed title");
        assertThat(saved.getExternalRef()).isEqualTo("JIRA-42");
        assertThat(saved.getStatus()).isEqualTo(DefectStatus.NEW);
        mvc.perform(post(base() + "/defects/" + d.getId()).param("title", "x").param("severity", "LOW")
                .param("priority", "LOW").with(user(as("VIEWER"))).with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    void defectsOfAnotherProjectAreNotFound() throws Exception {
        Defect foreign = defects.save(foreignDefect());
        var lead = as("QA_LEAD");
        mvc.perform(get(base() + "/defects/" + foreign.getId()).with(user(lead))).andExpect(status().isNotFound());
        mvc.perform(move(lead, foreign, DefectStatus.NEW, DefectStatus.TRIAGED)).andExpect(status().isNotFound());
        mvc.perform(post(base() + "/defects/" + foreign.getId()).param("title", "x").param("severity", "LOW")
                .param("priority", "LOW").with(user(lead)).with(csrf())).andExpect(status().isNotFound());
        assertThat(reload(foreign).getStatus()).isEqualTo(DefectStatus.NEW);
    }

    @Test
    void hostileTextIsEscaped() throws Exception {
        var tester = as("TESTER");
        mvc.perform(file(tester, "<script>alert(1)</script>").param("description", "<img src=x onerror=alert(1)>")
                .param("component", "<b>x</b>")).andExpect(status().isFound());
        Defect d = newest();
        mvc.perform(get(base() + "/defects/" + d.getId()).with(user(tester)))
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert"))))
                .andExpect(content().string(not(containsString("<img src=x"))))
                .andExpect(content().string(not(containsString("<b>x</b>"))));
        mvc.perform(get(base() + "/defects").with(user(tester)))
                .andExpect(content().string(not(containsString("<script>alert"))));
    }
}
