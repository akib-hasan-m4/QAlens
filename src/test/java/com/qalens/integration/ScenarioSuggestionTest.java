package com.qalens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qalens.domain.CaseOrigin;
import com.qalens.domain.CasePriority;
import com.qalens.domain.Organization;
import com.qalens.domain.Project;
import com.qalens.domain.Requirement;
import com.qalens.domain.RequirementLink;
import com.qalens.domain.RequirementPriority;
import com.qalens.domain.RequirementStatus;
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
import com.qalens.repository.RequirementLinkRepository;
import com.qalens.repository.RequirementRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Scenario suggestions for coverage gaps (M13), from the coverage page to accepted, linked cases. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "qalens.ai.provider=stub")
@Import(PostgresTestContainer.class)
class ScenarioSuggestionTest {

    @Autowired MockMvc mvc;
    @Autowired OrganizationRepository orgs;
    @Autowired AppUserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired RoleRepository roles;
    @Autowired UserProjectRoleRepository memberships;
    @Autowired RequirementRepository requirements;
    @Autowired RequirementLinkRepository links;
    @Autowired TestSuiteRepository suites;
    @Autowired TestCaseRepository cases;
    @Autowired TestCaseVersionRepository versions;
    @Autowired TestRunRepository runs;
    @Autowired TestExecutionRepository executions;
    @Autowired TestResultRepository results;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    private TestFixtures fx;
    private Organization acme;
    private Project project;
    private QalensUserDetails admin;

    @BeforeEach
    void seed() {
        fx = new TestFixtures(orgs, users, projects, roles, memberships, encoder);
        acme = fx.org("acme");
        project = fx.project(acme, "T" + System.nanoTime() % 100_000_000L);
        admin = as("ADMIN");
    }

    private QalensUserDetails as(String role) {
        var u = fx.user(acme, "scen-" + role.toLowerCase() + "@acme.test");
        fx.grant(u, project, role);
        return fx.principal(u);
    }

    private String url() {
        return "/o/acme/projects/" + project.getId() + "/requirements/";
    }

    private Requirement requirement(TestCase... linked) {
        Requirement r = requirements.save(new Requirement(project.getId(), admin.getId(), "SC-1", "Pay by card",
                "Cards are validated", RequirementStatus.APPROVED, RequirementPriority.MEDIUM));
        for (TestCase c : linked) {
            links.save(new RequirementLink(r.getId(), c.getId()));
        }
        return r;
    }

    private TestCase caseWith(String title, ResultOutcome... outcomes) {
        TestSuite suite = suites.save(new TestSuite(project.getId(), null, "Suite " + title, 0));
        TestCase tc = cases.save(new TestCase(suite.getId(), admin.getId()));
        tc.pointTo(versions.save(new TestCaseVersion(tc.getId(), 1, title, null, List.of(new TestStep("Do", "Done")),
                CasePriority.MEDIUM, CaseOrigin.MANUAL, admin.getId())));
        cases.save(tc);
        TestRun run = runs.save(new TestRun(project.getId(), null, "Run " + title, null, admin.getId()));
        TestExecution e = executions.save(new TestExecution(run.getId(), tc.getId(), tc.getCurrentVersionId()));
        for (ResultOutcome o : outcomes) {
            results.save(new TestResult(e.getId(), o, null, null, admin.getId()));
        }
        return tc;
    }

    private MockHttpServletRequestBuilder suggest(Requirement r, QalensUserDetails p) {
        return post(url() + r.getId() + "/suggest-scenarios").header("HX-Request", "true").with(user(p)).with(csrf());
    }

    private MockHttpServletRequestBuilder drafts(Requirement r, QalensUserDetails p, String... picked) {
        return post(url() + r.getId() + "/drafts/from-scenarios").param("scenario", picked).with(user(p)).with(csrf());
    }

    private String latestCall() {
        return jdbc.queryForObject("select feature || ' ' || prompt_version || ' ' || status || ' ' || output_ref "
                + "from ai_call_log where project_id = ? order by id desc limit 1", String.class, project.getId());
    }

    private int calls() {
        return jdbc.queryForObject("select count(*) from ai_call_log where project_id = ?", Integer.class,
                project.getId());
    }

    @Test
    void fromAGapToAcceptedAndLinkedCases() throws Exception {
        Requirement r = requirement();
        QalensUserDetails tester = as("TESTER");
        mvc.perform(suggest(r, tester)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Expired input is refused with a clear message")))
                .andExpect(content().string(not(containsString("Already linked"))))
                .andExpect(content().string(not(containsString("<html"))));
        assertThat(latestCall()).isEqualTo("SCENARIO_SUGGESTION scenario-v1 OK scenarios=3,dropped=0");

        mvc.perform(drafts(r, tester, "Main flow, with a comma", "Expired input")).andExpect(status().isOk())
                .andExpect(content().string(containsString("ai-drafts")))
                .andExpect(content().string(containsString("Main flow succeeds")))
                .andExpect(content().string(not(containsString("Boundary value is accepted"))));
        assertThat(latestCall()).isEqualTo("TEST_CASE_GENERATION scenario-case-v1 OK drafts=2,dropped=1");
        assertThat(links.casesOfRequirement(r.getId(), project.getId())).isEmpty();

        TestSuite suite = suites.save(new TestSuite(project.getId(), null, "Target", 0));
        mvc.perform(post(url() + r.getId() + "/drafts/accept").with(user(tester)).with(csrf())
                .param("suiteId", suite.getId().toString()).param("drafts[0].selected", "true")
                .param("drafts[0].title", "Main flow succeeds").param("drafts[0].priority", "HIGH")
                .param("drafts[0].steps[0].action", "Pay")).andExpect(status().isFound());
        assertThat(links.casesOfRequirement(r.getId(), project.getId())).hasSize(1);
    }

    @Test
    void aSingleTitleWithCommasIsOneScenario() throws Exception {
        mvc.perform(drafts(requirement(), admin, "Pay with Visa, Mastercard, or Amex")).andExpect(status().isOk());
        assertThat(latestCall()).endsWith("drafts=1,dropped=2");
    }

    @Test
    void aGapWithLinkedCasesSaysWhatIsOpenAndDropsRepeats() throws Exception {
        Requirement r = requirement(caseWith("Main flow completes with valid data"),
                caseWith("b", ResultOutcome.FAIL), caseWith("c", ResultOutcome.BLOCKED));
        mvc.perform(suggest(r, admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("1 untested, 1 failing, 1 blocked")))
                .andExpect(content().string(not(containsString("Main flow completes"))));
        assertThat(latestCall()).endsWith("scenarios=2,dropped=1");
    }

    @Test
    void aCoveredRequirementNeverReachesTheModel() throws Exception {
        Requirement r = requirement(caseWith("passed", ResultOutcome.PASS));
        mvc.perform(suggest(r, admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("no gap to fill")));
        mvc.perform(post(url() + r.getId() + "/suggest-scenarios").with(user(admin)).with(csrf()))
                .andExpect(status().isConflict()).andExpect(content().string(containsString("<html")));
        assertThat(calls()).isZero();
    }

    @Test
    void onlyEditorsMaySuggestAndSeeTheButton() throws Exception {
        Requirement r = requirement();
        for (String role : List.of("ADMIN", "QA_LEAD", "TESTER", "DEVELOPER", "VIEWER")) {
            boolean edits = !role.equals("DEVELOPER") && !role.equals("VIEWER");
            QalensUserDetails p = as(role);
            mvc.perform(suggest(r, p)).andExpect(edits ? status().isOk() : status().isForbidden());
            mvc.perform(drafts(r, p, "x")).andExpect(edits ? status().isOk() : status().isForbidden());
            mvc.perform(get("/o/acme/projects/" + project.getId() + "/traceability").with(user(p)))
                    .andExpect(content().string(edits ? containsString("suggest-scenarios")
                            : not(containsString("suggest-scenarios"))));
        }
        mvc.perform(post(url() + r.getId() + "/suggest-scenarios").with(user(admin))).andExpect(status().isForbidden());
    }

    @Test
    void theButtonIsOnlyOnGaps() throws Exception {
        Requirement covered = requirement(caseWith("passed", ResultOutcome.PASS));
        Requirement gap = requirement();
        mvc.perform(get("/o/acme/projects/" + project.getId() + "/traceability").with(user(admin)))
                .andExpect(content().string(containsString(gap.getId() + "/suggest-scenarios")))
                .andExpect(content().string(not(containsString(covered.getId() + "/suggest-scenarios"))));
    }

    @Test
    void anotherProjectsRequirementIsNotFound() throws Exception {
        Requirement r = requirement();
        project = fx.project(acme, "U" + System.nanoTime() % 100_000_000L);
        QalensUserDetails p = as("ADMIN");
        mvc.perform(suggest(r, p)).andExpect(status().isNotFound());
        mvc.perform(drafts(r, p, "x")).andExpect(status().isNotFound());
        assertThat(calls()).isZero();
    }

    @Test
    void badSelectionsAreRefusedWithoutAModelCall() throws Exception {
        Requirement r = requirement();
        mvc.perform(post(url() + r.getId() + "/drafts/from-scenarios").with(user(admin)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Tick at least one scenario")));
        mvc.perform(drafts(r, admin, "1", "2", "3", "4", "5", "6")).andExpect(status().isBadRequest());
        mvc.perform(drafts(r, admin, "x".repeat(201))).andExpect(status().isBadRequest());
        assertThat(calls()).isZero();
    }
}
