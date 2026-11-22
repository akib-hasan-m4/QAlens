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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qalens.domain.CaseOrigin;
import com.qalens.domain.CasePriority;
import com.qalens.domain.Milestone;
import com.qalens.domain.Organization;
import com.qalens.domain.PlanCase;
import com.qalens.domain.Project;
import com.qalens.domain.RunStatus;
import com.qalens.domain.TestCase;
import com.qalens.domain.TestCaseVersion;
import com.qalens.domain.TestExecution;
import com.qalens.domain.TestPlan;
import com.qalens.domain.TestRun;
import com.qalens.domain.TestStep;
import com.qalens.domain.TestSuite;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.ExecutionRow;
import com.qalens.repository.MilestoneRepository;
import com.qalens.repository.OrganizationRepository;
import com.qalens.repository.PlanCaseRepository;
import com.qalens.repository.ProjectRepository;
import com.qalens.repository.RoleRepository;
import com.qalens.repository.TestCaseRepository;
import com.qalens.repository.TestCaseVersionRepository;
import com.qalens.repository.TestExecutionRepository;
import com.qalens.repository.TestPlanRepository;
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

/** Test runs: role matrix, the version snapshot (spec rule 2), project scoping, assignment, closing, roll-up. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestContainer.class)
class RunTest {

    private static final List<String> ROLES = List.of("ADMIN", "QA_LEAD", "TESTER", "DEVELOPER", "VIEWER");
    private static final List<String> MAY_WRITE = List.of("ADMIN", "QA_LEAD", "TESTER");

    @Autowired MockMvc mvc;
    @Autowired OrganizationRepository orgs;
    @Autowired AppUserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired RoleRepository roles;
    @Autowired UserProjectRoleRepository memberships;
    @Autowired TestSuiteRepository suites;
    @Autowired TestCaseRepository cases;
    @Autowired TestCaseVersionRepository versions;
    @Autowired TestPlanRepository plans;
    @Autowired PlanCaseRepository planCases;
    @Autowired MilestoneRepository milestones;
    @Autowired TestRunRepository runs;
    @Autowired TestExecutionRepository executions;
    @Autowired PasswordEncoder encoder;

    private TestFixtures fx;
    private Organization acme;
    private Project project;
    private Project other;
    private TestSuite suite;

    @BeforeEach
    void seed() {
        fx = new TestFixtures(orgs, users, projects, roles, memberships, encoder);
        acme = fx.org("acme");
        // A fresh pair of projects per test, so runs from other tests never show up.
        String tag = Long.toString(System.nanoTime() % 100_000_000L);
        project = fx.project(acme, "R" + tag);
        other = fx.project(acme, "S" + tag);
        suite = suites.save(new TestSuite(project.getId(), null, "Checkout", 0));
    }

    private QalensUserDetails as(String role) {
        var user = fx.user(acme, "run-" + role.toLowerCase() + "@acme.test");
        fx.grant(user, project, role);
        return fx.principal(user);
    }

    private String base() {
        return "/o/acme/projects/" + project.getId();
    }

    private TestCase newCase(TestSuite in, String title) {
        Long author = as("ADMIN").getId();
        TestCase tc = cases.save(new TestCase(in.getId(), author));
        TestCaseVersion v = versions.save(new TestCaseVersion(tc.getId(), 1, title, "Signed in",
                List.of(new TestStep("Open " + title, "It opens")), CasePriority.MEDIUM, CaseOrigin.MANUAL, author));
        tc.pointTo(v);
        return cases.save(tc);
    }

    private TestPlan planWith(String name, Long milestoneId, TestCase... picked) {
        TestPlan plan = plans.save(new TestPlan(project.getId(), name, milestoneId));
        for (int i = 0; i < picked.length; i++) {
            planCases.save(new PlanCase(plan.getId(), picked[i].getId(), i));
        }
        return plan;
    }

    private MockHttpServletRequestBuilder createRun(QalensUserDetails p, String name, Long planId, Long... caseIds) {
        var request = post(base() + "/runs").param("name", name).with(user(p)).with(csrf());
        if (planId != null) {
            request.param("planId", String.valueOf(planId));
        }
        for (Long id : caseIds) {
            request.param("caseIds", String.valueOf(id));
        }
        return request;
    }

    private TestRun onlyRun() {
        List<TestRun> found = runs.findByProjectIdOrderByIdDesc(project.getId());
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    private List<ExecutionRow> board(TestRun run) {
        return executions.findRows(run.getId());
    }

    @Test
    void everyRoleReadsButOnlyAdminLeadAndTesterStartRuns() throws Exception {
        TestCase a = newCase(suite, "Open cart");
        for (String role : ROLES) {
            var p = as(role);
            mvc.perform(get(base() + "/runs").with(user(p))).andExpect(status().isOk());
            var request = createRun(p, "Run by " + role, null, a.getId());
            if (MAY_WRITE.contains(role)) {
                mvc.perform(request).andExpect(status().isFound()).andExpect(redirectedUrlPattern(base() + "/runs/*"));
                mvc.perform(get(base() + "/runs/new").with(user(p))).andExpect(status().isOk());
            } else {
                mvc.perform(request).andExpect(status().isForbidden());
                mvc.perform(get(base() + "/runs/new").with(user(p))).andExpect(status().isForbidden());
            }
        }
        assertThat(runs.findByProjectIdOrderByIdDesc(project.getId())).extracting(TestRun::getName)
                .containsExactlyInAnyOrder("Run by ADMIN", "Run by QA_LEAD", "Run by TESTER");
        mvc.perform(get(base() + "/runs").with(user(as("VIEWER"))))
                .andExpect(content().string(containsString("Run by TESTER")))
                .andExpect(content().string(not(containsString("id=\"new-run\""))));
    }

    /** Spec rule 2: editing a case after the run started does not change what the run shows or points at. */
    @Test
    void aRunFreezesEachCaseAtTheVersionCurrentWhenItStarted() throws Exception {
        TestCase a = newCase(suite, "Pay by card");
        Long frozenVersion = a.getCurrentVersionId();
        TestPlan plan = planWith("Regression", null, a);
        mvc.perform(createRun(as("TESTER"), "Regression 1", plan.getId())).andExpect(status().isFound());
        TestRun run = onlyRun();

        mvc.perform(post(base() + "/cases/" + a.getId()).param("title", "Pay by card v2").param("priority", "HIGH")
                        .param("steps[0].action", "Changed action").param("steps[0].expected", "Changed result")
                        .with(user(as("TESTER"))).with(csrf()))
                .andExpect(status().isFound());
        assertThat(cases.findInProject(a.getId(), project.getId()).orElseThrow().getCurrentVersionId())
                .isNotEqualTo(frozenVersion);

        List<ExecutionRow> rows = board(run);
        assertThat(rows).singleElement().satisfies(r -> {
            assertThat(r.getCaseVersionId()).isEqualTo(frozenVersion);
            assertThat(r.getVersionNo()).isEqualTo(1);
        });
        var viewer = user(as("VIEWER"));
        mvc.perform(get(base() + "/runs/" + run.getId()).with(viewer))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Pay by card")))
                .andExpect(content().string(not(containsString("Pay by card v2"))))
                .andExpect(content().string(containsString("case now v2")));
        mvc.perform(get(base() + "/runs/" + run.getId() + "/executions/" + rows.get(0).getExecutionId()).with(viewer))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Pinned to v1")))
                .andExpect(content().string(containsString("Open Pay by card")))
                .andExpect(content().string(not(containsString("Changed action"))));

        // A run started now picks up the new version.
        mvc.perform(createRun(as("TESTER"), "Regression 2", plan.getId())).andExpect(status().isFound());
        TestRun second = runs.findByProjectIdOrderByIdDesc(project.getId()).get(0);
        assertThat(board(second)).singleElement().extracting(ExecutionRow::getVersionNo).isEqualTo(2);
    }

    @Test
    void anAdHocRunKeepsThePickedOrderAndDropsRepeats() throws Exception {
        TestCase a = newCase(suite, "A");
        TestCase b = newCase(suite, "B");
        mvc.perform(createRun(as("QA_LEAD"), "Ad hoc", null, b.getId(), a.getId(), b.getId()))
                .andExpect(status().isFound());
        TestRun run = onlyRun();
        assertThat(run.getPlanId()).isNull();
        assertThat(run.getStatus()).isEqualTo(RunStatus.OPEN);
        assertThat(board(run)).extracting(ExecutionRow::getCaseId).containsExactly(b.getId(), a.getId());
        mvc.perform(get(base() + "/runs/" + run.getId()).with(user(as("VIEWER"))))
                .andExpect(content().string(containsString("Ad-hoc selection")))
                .andExpect(content().string(containsString("0 of 2 tested")));
    }

    @Test
    void aRunNeedsExactlyOneSourceAndAValidName() throws Exception {
        TestCase a = newCase(suite, "A");
        TestPlan plan = planWith("Has cases", null, a);
        TestPlan empty = planWith("Empty", null);
        var admin = as("ADMIN");

        mvc.perform(createRun(admin, "Both", plan.getId(), a.getId())).andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("not both")));
        mvc.perform(createRun(admin, "Neither", null)).andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Pick at least one test case")));
        mvc.perform(createRun(admin, "Empty plan", empty.getId())).andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("This plan has no test cases yet")));
        mvc.perform(createRun(admin, " ", null, a.getId())).andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("Name is required")));
        mvc.perform(createRun(admin, "Long build", null, a.getId()).param("buildRef", "x".repeat(101)))
                .andExpect(status().isBadRequest());
        assertThat(runs.findByProjectIdOrderByIdDesc(project.getId())).isEmpty();
    }

    @Test
    void idsFromAnotherProjectAreNotFoundAndCreateNothing() throws Exception {
        TestCase mine = newCase(suite, "Mine");
        TestSuite foreignSuite = suites.save(new TestSuite(other.getId(), null, "Foreign", 0));
        TestCase foreign = newCase(foreignSuite, "Foreign case");
        TestPlan foreignPlan = plans.save(new TestPlan(other.getId(), "Theirs", null));
        var admin = as("ADMIN");

        mvc.perform(createRun(admin, "Mixed", null, mine.getId(), foreign.getId())).andExpect(status().isNotFound());
        mvc.perform(createRun(admin, "Foreign plan", foreignPlan.getId())).andExpect(status().isNotFound());
        assertThat(runs.findByProjectIdOrderByIdDesc(project.getId())).isEmpty();

        TestRun foreignRun = runs.save(new TestRun(other.getId(), null, "Their run", null, admin.getId()));
        TestExecution foreignExecution = executions.save(new TestExecution(foreignRun.getId(), foreign.getId(),
                foreign.getCurrentVersionId()));
        mvc.perform(get(base() + "/runs/" + foreignRun.getId()).with(user(admin))).andExpect(status().isNotFound());
        mvc.perform(post(base() + "/runs/" + foreignRun.getId() + "/close").with(user(admin)).with(csrf()))
                .andExpect(status().isNotFound());

        mvc.perform(createRun(admin, "Mine", null, mine.getId())).andExpect(status().isFound());
        TestRun run = onlyRun();
        mvc.perform(get(base() + "/runs/" + run.getId() + "/executions/" + foreignExecution.getId())
                .with(user(admin))).andExpect(status().isNotFound());
        mvc.perform(post(base() + "/runs/" + run.getId() + "/assign")
                        .param("executionIds", String.valueOf(foreignExecution.getId()))
                        .param("assigneeId", String.valueOf(admin.getId())).with(user(admin)).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(executions.findRows(foreignRun.getId())).singleElement()
                .extracting(ExecutionRow::getAssigneeId).isNull();
        mvc.perform(get(base() + "/runs/abc").with(user(admin))).andExpect(status().isNotFound());

        var outsider = fx.principal(fx.user(acme, "run-outsider@acme.test"));
        mvc.perform(get(base() + "/runs").with(user(outsider))).andExpect(status().isNotFound());
        mvc.perform(get(base() + "/runs/" + run.getId()).with(user(outsider))).andExpect(status().isNotFound());
    }

    @Test
    void executionsAreAssignedOnlyToMembersWhoMayRecordResults() throws Exception {
        TestCase a = newCase(suite, "A");
        TestCase b = newCase(suite, "B");
        var lead = as("QA_LEAD");
        var tester = as("TESTER");
        var viewer = as("VIEWER");
        mvc.perform(createRun(lead, "Assign me", null, a.getId(), b.getId())).andExpect(status().isFound());
        TestRun run = onlyRun();
        List<ExecutionRow> rows = board(run);
        Long first = rows.get(0).getExecutionId();
        Long second = rows.get(1).getExecutionId();
        String assign = base() + "/runs/" + run.getId() + "/assign";

        mvc.perform(post(assign).param("executionIds", first.toString(), second.toString())
                        .param("assigneeId", tester.getId().toString()).with(user(lead)).with(csrf()))
                .andExpect(status().isFound()).andExpect(flash().attribute("notice", "Assigned 2 test cases."));
        assertThat(board(run)).extracting(ExecutionRow::getAssigneeId).containsOnly(tester.getId());
        mvc.perform(get(base() + "/runs/" + run.getId()).with(user(viewer)))
                .andExpect(content().string(containsString(tester.getDisplayName())))
                .andExpect(content().string(not(containsString("assign-form"))));

        mvc.perform(post(assign).param("executionIds", first.toString()).param("assigneeId", "")
                        .with(user(lead)).with(csrf()))
                .andExpect(flash().attribute("notice", "Unassigned 1 test case."));
        assertThat(board(run)).extracting(ExecutionRow::getAssigneeId).containsExactly(null, tester.getId());

        // A viewer may not be given work; a non-member is not disclosed; nothing changes either way.
        mvc.perform(post(assign).param("executionIds", first.toString())
                        .param("assigneeId", viewer.getId().toString()).with(user(lead)).with(csrf()))
                .andExpect(flash().attributeExists("error"));
        var outsider = fx.user(acme, "run-stranger@acme.test");
        mvc.perform(post(assign).param("executionIds", first.toString())
                        .param("assigneeId", outsider.getId().toString()).with(user(lead)).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post(assign).param("assigneeId", tester.getId().toString()).with(user(lead)).with(csrf()))
                .andExpect(flash().attribute("error", "Pick at least one test case to assign."));
        for (String role : List.of("DEVELOPER", "VIEWER")) {
            mvc.perform(post(assign).param("executionIds", first.toString())
                            .param("assigneeId", tester.getId().toString()).with(user(as(role))).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        assertThat(board(run)).extracting(ExecutionRow::getAssigneeId).containsExactly(null, tester.getId());
    }

    @Test
    void aClosedRunCannotBeClosedAgainOrReassigned() throws Exception {
        TestCase a = newCase(suite, "A");
        var tester = as("TESTER");
        mvc.perform(createRun(tester, "To close", null, a.getId())).andExpect(status().isFound());
        TestRun run = onlyRun();
        String close = base() + "/runs/" + run.getId() + "/close";

        for (String role : List.of("DEVELOPER", "VIEWER")) {
            mvc.perform(post(close).with(user(as(role))).with(csrf())).andExpect(status().isForbidden());
        }
        mvc.perform(post(close).with(user(tester)).with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());
        mvc.perform(post(close).with(user(tester)).with(csrf())).andExpect(status().isFound());
        TestRun closed = runs.findByIdAndProjectId(run.getId(), project.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(RunStatus.CLOSED);
        assertThat(closed.getClosedAt()).isNotNull();

        mvc.perform(post(close).with(user(tester)).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(base() + "/runs/" + run.getId() + "/assign")
                        .param("executionIds", board(run).get(0).getExecutionId().toString())
                        .param("assigneeId", tester.getId().toString()).with(user(tester)).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(board(run)).extracting(ExecutionRow::getAssigneeId).containsOnlyNulls();
        mvc.perform(get(base() + "/runs/" + run.getId()).with(user(tester)))
                .andExpect(content().string(containsString("Closed")))
                .andExpect(content().string(not(containsString("close-run"))))
                .andExpect(content().string(not(containsString("assign-form"))));
    }

    @Test
    void theMilestoneAndPlanRollUpTheirRuns() throws Exception {
        TestCase a = newCase(suite, "A");
        TestCase b = newCase(suite, "B");
        Milestone ms = milestones.save(new Milestone(project.getId(), "Release 3.0", null));
        TestPlan plan = planWith("Release plan", ms.getId(), a, b);
        TestPlan untied = planWith("Untied plan", null, a);
        var lead = as("QA_LEAD");
        mvc.perform(createRun(lead, "RC1", plan.getId())).andExpect(status().isFound());
        mvc.perform(createRun(lead, "RC2", plan.getId())).andExpect(status().isFound());
        mvc.perform(createRun(lead, "Unrelated", untied.getId())).andExpect(status().isFound());
        TestRun rc2 = runs.findByProjectIdOrderByIdDesc(project.getId()).stream()
                .filter(r -> r.getName().equals("RC2")).findFirst().orElseThrow();
        mvc.perform(post(base() + "/runs/" + rc2.getId() + "/close").with(user(lead)).with(csrf()))
                .andExpect(status().isFound());

        var viewer = user(as("VIEWER"));
        mvc.perform(get(base() + "/milestones/" + ms.getId()).with(viewer))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"rollup-runs\">2<")))
                .andExpect(content().string(containsString("id=\"rollup-open-runs\">1<")))
                .andExpect(content().string(containsString("0 of 4 tested")))
                .andExpect(content().string(containsString("RC1")))
                .andExpect(content().string(not(containsString("Unrelated"))));
        mvc.perform(get(base() + "/runs/" + rc2.getId()).with(viewer))
                .andExpect(content().string(containsString("Release 3.0")));
        mvc.perform(get(base() + "/plans/" + plan.getId()).with(viewer))
                .andExpect(content().string(containsString("RC2")))
                .andExpect(content().string(not(containsString("start-run"))));
        mvc.perform(get(base() + "/plans/" + plan.getId()).with(user(lead)))
                .andExpect(content().string(containsString("start-run")));
    }

    @Test
    void hostileNamesAreEscaped() throws Exception {
        TestCase a = newCase(suite, "A");
        var admin = as("ADMIN");
        mvc.perform(createRun(admin, "<script>alert(1)</script>", null, a.getId()).param("buildRef", "<b>x</b>"))
                .andExpect(status().isFound());
        TestRun run = onlyRun();
        mvc.perform(get(base() + "/runs").with(user(admin)))
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert"))));
        mvc.perform(get(base() + "/runs/" + run.getId()).with(user(admin)))
                .andExpect(content().string(containsString("&lt;b&gt;x&lt;/b&gt;")))
                .andExpect(content().string(not(containsString("<b>x</b>"))));
    }
}
