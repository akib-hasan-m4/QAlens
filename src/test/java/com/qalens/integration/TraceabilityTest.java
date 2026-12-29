package com.qalens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qalens.domain.CaseOrigin;
import com.qalens.domain.CasePriority;
import com.qalens.domain.CoverageStatus;
import com.qalens.domain.ExecutionStatus;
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
import com.qalens.repository.TracedCaseRow;
import com.qalens.repository.UserProjectRoleRepository;
import com.qalens.security.QalensUserDetails;
import com.qalens.service.requirement.TraceabilityView;
import com.qalens.service.requirement.TraceabilityView.Row;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** The traceability matrix (M2): coverage rules, latest results across runs, filters, paging and access. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestContainer.class)
class TraceabilityTest {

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
        var u = fx.user(acme, "trace-" + role.toLowerCase() + "@acme.test");
        fx.grant(u, project, role);
        return fx.principal(u);
    }

    private String url() {
        return "/o/acme/projects/" + project.getId() + "/traceability";
    }

    private Requirement requirement(String key, String title, RequirementStatus status, TestCase... linked) {
        Requirement r = requirements.save(new Requirement(project.getId(), admin.getId(), key, title, null, status,
                RequirementPriority.MEDIUM));
        for (TestCase c : linked) {
            links.save(new RequirementLink(r.getId(), c.getId()));
        }
        return r;
    }

    private Requirement requirement(String title, TestCase... linked) {
        return requirement(null, title, RequirementStatus.APPROVED, linked);
    }

    private TestCase newCase(String title) {
        TestSuite suite = suites.save(new TestSuite(project.getId(), null, "Suite " + title, 0));
        return newVersion(cases.save(new TestCase(suite.getId(), admin.getId())), 1, title);
    }

    private TestCase newVersion(TestCase tc, int no, String title) {
        tc.pointTo(versions.save(new TestCaseVersion(tc.getId(), no, title, null,
                List.of(new TestStep("Do", "Done")), CasePriority.MEDIUM, CaseOrigin.MANUAL, admin.getId())));
        return cases.save(tc);
    }

    /** Adds the case to a new run and records the outcomes there in order; none leaves it untested in that run. */
    private TestExecution run(TestCase c, ResultOutcome... outcomes) {
        TestRun run = runs.save(new TestRun(project.getId(), null, "Run " + System.nanoTime(), null, admin.getId()));
        TestExecution e = executions.save(new TestExecution(run.getId(), c.getId(), c.getCurrentVersionId()));
        for (ResultOutcome o : outcomes) {
            results.save(new TestResult(e.getId(), o, null, null, admin.getId()));
        }
        return e;
    }

    private TestCase caseWith(String title, ResultOutcome... outcomes) {
        TestCase c = newCase(title);
        run(c, outcomes);
        return c;
    }

    private ResultActions open(String query) throws Exception {
        return mvc.perform(get(URI.create(url() + query)).with(user(admin))).andExpect(status().isOk());
    }

    private TraceabilityView matrix(String query) throws Exception {
        return (TraceabilityView) open(query).andReturn().getModelAndView().getModel().get("matrix");
    }

    private Row row(Requirement r) throws Exception {
        return matrix("").rows().stream().filter(x -> x.requirement().id() == r.getId()).findFirst().orElseThrow();
    }

    private static List<String> titles(TraceabilityView view) {
        return view.rows().stream().map(r -> r.requirement().title()).toList();
    }

    @Test
    void eachCoverageStatusAndTheTotals() throws Exception {
        requirement("no cases");
        requirement("never run", newCase("a"));
        requirement("only failed", caseWith("b", ResultOutcome.FAIL));
        requirement("passed", caseWith("c", ResultOutcome.PASS));
        requirement("passed then failed", caseWith("d", ResultOutcome.PASS, ResultOutcome.FAIL));

        TraceabilityView view = matrix("");
        assertThat(view.rows()).extracting(r -> r.requirement().title(), r -> r.requirement().cases(),
                r -> r.requirement().latest(), r -> r.requirement().status()).containsExactly(
                tuple("no cases", 0, null, CoverageStatus.NO_CASES),
                tuple("never run", 1, ExecutionStatus.UNTESTED, CoverageStatus.NEVER_PASSED),
                tuple("only failed", 1, ExecutionStatus.FAIL, CoverageStatus.NEVER_PASSED),
                tuple("passed", 1, ExecutionStatus.PASS, CoverageStatus.COVERED),
                tuple("passed then failed", 1, ExecutionStatus.FAIL, CoverageStatus.COVERED));
        open("").andExpect(content().string(
                containsString("5 requirements · 2 covered (40%) · 3 gaps · 2 failing")));
    }

    @Test
    void aRequirementTakesTheWorstLatestResultOfItsCases() throws Exception {
        TestCase pass = caseWith("pass", ResultOutcome.PASS);
        TestCase skip = caseWith("skip", ResultOutcome.SKIPPED);
        TestCase untested = newCase("untested");
        TestCase blocked = caseWith("blocked", ResultOutcome.BLOCKED);
        TestCase fail = caseWith("fail", ResultOutcome.FAIL);

        assertThat(row(requirement("1", pass)).requirement().latest()).isEqualTo(ExecutionStatus.PASS);
        assertThat(row(requirement("2", pass, skip)).requirement().latest()).isEqualTo(ExecutionStatus.SKIPPED);
        assertThat(row(requirement("3", pass, skip, untested)).requirement().latest())
                .isEqualTo(ExecutionStatus.UNTESTED);
        assertThat(row(requirement("4", pass, skip, untested, blocked)).requirement().latest())
                .isEqualTo(ExecutionStatus.BLOCKED);
        Row all = row(requirement("5", pass, skip, untested, blocked, fail));
        assertThat(all.requirement().latest()).isEqualTo(ExecutionStatus.FAIL);
        assertThat(all.requirement().cases()).isEqualTo(5);
        assertThat(all.requirement().status()).isEqualTo(CoverageStatus.COVERED);
    }

    @Test
    void theNewestResultInAnyRunCountsAndJoiningANewRunDoesNotResetIt() throws Exception {
        TestCase c = newCase("several runs");
        TestExecution first = run(c, ResultOutcome.FAIL);
        TestExecution second = run(c, ResultOutcome.PASS);
        run(c);
        Requirement r = requirement("runs", c);
        TracedCaseRow traced = row(r).cases().get(0);
        assertThat(traced.latest()).isEqualTo(ExecutionStatus.PASS);
        assertThat(traced.executionId()).isEqualTo(second.getId());
        open("").andExpect(content().string(
                containsString("/runs/" + second.getRunId() + "/executions/" + second.getId())));

        results.save(new TestResult(first.getId(), ResultOutcome.BLOCKED, null, null, admin.getId()));
        assertThat(row(r).requirement().latest()).isEqualTo(ExecutionStatus.BLOCKED);
        assertThat(row(r).cases().get(0).executionId()).isEqualTo(first.getId());
    }

    @Test
    void aResultOnAnEarlierVersionIsMarked() throws Exception {
        TestCase c = caseWith("before edit", ResultOutcome.PASS);
        Requirement r = requirement("versions", c);
        assertThat(row(r).cases().get(0).outdated()).isFalse();
        newVersion(c, 2, "after edit");
        TracedCaseRow traced = row(r).cases().get(0);
        assertThat(traced.outdated()).isTrue();
        assertThat(traced.title()).isEqualTo("after edit");
        assertThat(traced.testedVersion()).isEqualTo(1);
        open("").andExpect(content().string(containsString("Older version, now v2")));
        run(c, ResultOutcome.PASS);
        assertThat(row(r).cases().get(0).outdated()).isFalse();
    }

    @Test
    void aCaseLinkedToTwoRequirementsCountsForBoth() throws Exception {
        TestCase shared = caseWith("shared", ResultOutcome.PASS);
        Requirement one = requirement("one", shared);
        Requirement two = requirement("two", shared, caseWith("extra", ResultOutcome.PASS));
        assertThat(row(one).cases()).extracting(TracedCaseRow::caseId).containsExactly(shared.getId());
        assertThat(row(two).cases()).hasSize(2);
        assertThat(matrix("").totals().covered()).isEqualTo(2);
    }

    @Test
    void filtersAndSearchNarrowTheListButNotTheTotals() throws Exception {
        requirement("PAY-1", "Refund 100% of the price", RequirementStatus.APPROVED);
        requirement("PAY-2", "Card payment", RequirementStatus.DRAFT,
                caseWith("x", ResultOutcome.PASS, ResultOutcome.FAIL));
        requirement("NET-1", "Webhook", RequirementStatus.APPROVED, caseWith("y", ResultOutcome.PASS));

        assertThat(titles(matrix("?show=gaps"))).containsExactly("Refund 100% of the price");
        assertThat(titles(matrix("?show=failing"))).containsExactly("Card payment");
        assertThat(titles(matrix("?q=pay-"))).containsExactly("Refund 100% of the price", "Card payment");
        assertThat(titles(matrix("?q=WEBHOOK"))).containsExactly("Webhook");
        TraceabilityView percent = matrix("?q=%25");
        assertThat(titles(percent)).as("the wildcard is literal").containsExactly("Refund 100% of the price");
        assertThat(percent.totals().total()).isEqualTo(3);
        assertThat(titles(matrix("?show=nonsense"))).hasSize(3);
        open("?q=nothing-like-this").andExpect(content().string(containsString("No requirements match.")));
    }

    @Test
    void deprecatedRequirementsAreLeftOutUnlessAskedFor() throws Exception {
        requirement(null, "current", RequirementStatus.APPROVED);
        requirement(null, "retired", RequirementStatus.DEPRECATED);
        assertThat(titles(matrix(""))).containsExactly("current");
        assertThat(matrix("").totals().total()).isEqualTo(1);
        assertThat(titles(matrix("?deprecated=true"))).containsExactly("current", "retired");
        assertThat(matrix("?deprecated=true").totals().total()).isEqualTo(2);
    }

    @Test
    void longListsArePagedAndLinksKeepTheFilter() throws Exception {
        for (int i = 1; i <= 51; i++) {
            requirement("item " + i);
        }
        assertThat(matrix("").rows()).hasSize(50);
        assertThat(titles(matrix("?page=2"))).containsExactly("item 51");
        assertThat(matrix("?page=99").page()).isEqualTo(2);
        assertThat(matrix("?page=-3").page()).isEqualTo(1);
        open("?show=gaps&q=item").andExpect(content().string(
                containsString("traceability?show=gaps&amp;q=item&amp;deprecated=false&amp;page=2")));
    }

    @Test
    void anEmptyProjectShowsZeroes() throws Exception {
        open("").andExpect(content().string(containsString("0 requirements · 0 covered (0%) · 0 gaps · 0 failing")));
    }

    @Test
    void titlesAreEscaped() throws Exception {
        requirement("<script>alert(1)</script>");
        open("").andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
    }

    @Test
    void everyRoleReadsItAndOnlyEditorsAreOfferedToAddCases() throws Exception {
        requirement("uncovered");
        for (String role : List.of("ADMIN", "QA_LEAD", "TESTER", "DEVELOPER", "VIEWER")) {
            boolean edits = !role.equals("DEVELOPER") && !role.equals("VIEWER");
            mvc.perform(get(url()).with(user(as(role)))).andExpect(status().isOk())
                    .andExpect(content().string(edits ? containsString("Add cases") : not(containsString("Add cases"))));
        }
    }

    @Test
    void nonMembersAndOtherOrganisationsGet404() throws Exception {
        QalensUserDetails outsider = fx.principal(fx.user(acme, "trace-outsider@acme.test"));
        mvc.perform(get(url()).with(user(outsider))).andExpect(status().isNotFound());

        Organization globex = fx.org("globex");
        QalensUserDetails foreign = fx.principal(fx.user(globex, "trace@globex.test"));
        mvc.perform(get(url()).with(user(foreign))).andExpect(status().isNotFound());
        mvc.perform(get(url().replace("/acme/", "/globex/")).with(user(foreign))).andExpect(status().isNotFound());
    }
}
