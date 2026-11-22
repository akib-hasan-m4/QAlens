package com.qalens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qalens.domain.CaseOrigin;
import com.qalens.domain.CasePriority;
import com.qalens.domain.Milestone;
import com.qalens.domain.Organization;
import com.qalens.domain.PlanCase;
import com.qalens.domain.Project;
import com.qalens.domain.TestCase;
import com.qalens.domain.TestCaseVersion;
import com.qalens.domain.TestPlan;
import com.qalens.domain.TestStep;
import com.qalens.domain.TestSuite;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.MilestoneRepository;
import com.qalens.repository.OrganizationRepository;
import com.qalens.repository.PlanCaseRepository;
import com.qalens.repository.ProjectRepository;
import com.qalens.repository.RoleRepository;
import com.qalens.repository.TestCaseRepository;
import com.qalens.repository.TestCaseVersionRepository;
import com.qalens.repository.TestPlanRepository;
import com.qalens.repository.TestSuiteRepository;
import com.qalens.repository.UserProjectRoleRepository;
import com.qalens.security.QalensUserDetails;
import java.time.LocalDate;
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

/** Plans and milestones: role matrix, project scoping, the plan builder and the milestone roll-up. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestContainer.class)
class PlanMilestoneTest {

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
    @Autowired PasswordEncoder encoder;

    private TestFixtures fx;
    private Organization acme;
    private Project project;
    private Project other;
    private TestSuite suite;
    private TestSuite child;

    @BeforeEach
    void seed() {
        fx = new TestFixtures(orgs, users, projects, roles, memberships, encoder);
        acme = fx.org("acme");
        // A fresh pair of projects per test, so plans and milestones from other tests never show up.
        String tag = Long.toString(System.nanoTime() % 100_000_000L);
        project = fx.project(acme, "P" + tag);
        other = fx.project(acme, "Q" + tag);
        suite = suites.save(new TestSuite(project.getId(), null, "Checkout", 0));
        child = suites.save(new TestSuite(project.getId(), suite.getId(), "Payments", 0));
    }

    private QalensUserDetails as(String role) {
        var user = fx.user(acme, "pln-" + role.toLowerCase() + "@acme.test");
        fx.grant(user, project, role);
        return fx.principal(user);
    }

    private String base() {
        return "/o/acme/projects/" + project.getId();
    }

    private TestCase newCase(TestSuite in, String title) {
        Long author = as("ADMIN").getId();
        TestCase tc = cases.save(new TestCase(in.getId(), author));
        TestCaseVersion v = versions.save(new TestCaseVersion(tc.getId(), 1, title, null,
                List.of(new TestStep("a", "b")), CasePriority.MEDIUM, CaseOrigin.MANUAL, author));
        tc.pointTo(v);
        return cases.save(tc);
    }

    private MockHttpServletRequestBuilder select(Long planId, QalensUserDetails p, Long... caseIds) {
        var request = post(base() + "/plans/" + planId + "/cases").with(user(p)).with(csrf());
        for (Long id : caseIds) {
            request.param("caseIds", String.valueOf(id));
        }
        return request;
    }

    private List<Long> selection(Long planId) {
        return planCases.findByIdPlanIdOrderByPositionAsc(planId).stream().map(PlanCase::getCaseId).toList();
    }

    @Test
    void everyRoleReadsButOnlyAdminLeadAndTesterCreate() throws Exception {
        for (String role : ROLES) {
            var p = as(role);
            mvc.perform(get(base() + "/plans").with(user(p))).andExpect(status().isOk());
            mvc.perform(get(base() + "/milestones").with(user(p))).andExpect(status().isOk());
            var newPlan = post(base() + "/plans").param("name", "Plan by " + role).with(user(p)).with(csrf());
            var newMilestone = post(base() + "/milestones").param("name", "MS by " + role)
                    .param("dueDate", "2026-12-01").with(user(p)).with(csrf());
            if (MAY_WRITE.contains(role)) {
                mvc.perform(newPlan).andExpect(status().isFound()).andExpect(redirectedUrlPattern(base() + "/plans/*"));
                mvc.perform(newMilestone).andExpect(status().isFound())
                        .andExpect(redirectedUrlPattern(base() + "/milestones/*"));
            } else {
                mvc.perform(newPlan).andExpect(status().isForbidden());
                mvc.perform(newMilestone).andExpect(status().isForbidden());
            }
        }
        assertThat(plans.findByProjectIdOrderByIdDesc(project.getId())).extracting(TestPlan::getName)
                .containsExactlyInAnyOrder("Plan by ADMIN", "Plan by QA_LEAD", "Plan by TESTER");
        assertThat(milestones.findByProjectIdOrderByCompletedAscDueDateAscIdAsc(project.getId())).hasSize(3);
    }

    @Test
    void theBuilderReplacesTheSelectionInOrderAndDropsRepeats() throws Exception {
        TestCase a = newCase(suite, "Open cart");
        TestCase b = newCase(child, "Pay by card");
        TestCase c = newCase(child, "Pay by voucher");
        TestPlan plan = plans.save(new TestPlan(project.getId(), "Regression", null));
        var tester = as("TESTER");

        mvc.perform(select(plan.getId(), tester, b.getId(), a.getId(), b.getId())).andExpect(status().isFound());
        assertThat(selection(plan.getId())).containsExactly(b.getId(), a.getId());

        mvc.perform(get(base() + "/plans/" + plan.getId()).with(user(as("VIEWER"))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("2 test cases")))
                .andExpect(content().string(containsString("Pay by card")))
                .andExpect(content().string(not(containsString("plan-builder"))));

        // Editors see every suite of the tree, with current selections ticked.
        mvc.perform(get(base() + "/plans/" + plan.getId()).with(user(tester)))
                .andExpect(content().string(containsString("plan-builder")))
                .andExpect(content().string(containsString("Pay by voucher")))
                .andExpect(content().string(containsString("builder-suite depth-1")));

        mvc.perform(select(plan.getId(), tester, c.getId())).andExpect(status().isFound());
        assertThat(selection(plan.getId())).containsExactly(c.getId());

        mvc.perform(select(plan.getId(), tester)).andExpect(status().isFound());
        assertThat(selection(plan.getId())).isEmpty();
    }

    @Test
    void aPlanShowsEachCaseAtItsCurrentVersion() throws Exception {
        TestCase a = newCase(suite, "Old title");
        TestPlan plan = plans.save(new TestPlan(project.getId(), "Smoke", null));
        mvc.perform(select(plan.getId(), as("ADMIN"), a.getId())).andExpect(status().isFound());
        mvc.perform(post(base() + "/cases/" + a.getId()).param("title", "New title").param("priority", "HIGH")
                        .param("steps[0].action", "x").param("steps[0].expected", "y")
                        .with(user(as("TESTER"))).with(csrf()))
                .andExpect(status().isFound());
        mvc.perform(get(base() + "/plans/" + plan.getId()).with(user(as("VIEWER"))))
                .andExpect(content().string(containsString("New title")))
                .andExpect(content().string(containsString("v2")))
                .andExpect(content().string(not(containsString("Old title"))));
    }

    @Test
    void developerAndViewerCannotChangeTheSelection() throws Exception {
        TestCase a = newCase(suite, "Guarded");
        TestPlan plan = plans.save(new TestPlan(project.getId(), "Guarded plan", null));
        for (String role : List.of("DEVELOPER", "VIEWER")) {
            mvc.perform(select(plan.getId(), as(role), a.getId())).andExpect(status().isForbidden());
            mvc.perform(post(base() + "/plans/" + plan.getId()).param("name", "Renamed").with(user(as(role)))
                    .with(csrf())).andExpect(status().isForbidden());
        }
        assertThat(selection(plan.getId())).isEmpty();
        mvc.perform(select(plan.getId(), as("ADMIN"), a.getId()).with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void idsFromAnotherProjectAreNotFoundAndChangeNothing() throws Exception {
        TestCase mine = newCase(suite, "Mine");
        TestSuite foreignSuite = suites.save(new TestSuite(other.getId(), null, "Foreign", 0));
        TestCase foreign = newCase(foreignSuite, "Foreign case");
        Milestone foreignMs = milestones.save(new Milestone(other.getId(), "Foreign release", null));
        TestPlan plan = plans.save(new TestPlan(project.getId(), "Scoped", null));
        TestPlan foreignPlan = plans.save(new TestPlan(other.getId(), "Theirs", null));
        var admin = as("ADMIN");

        mvc.perform(select(plan.getId(), admin, mine.getId())).andExpect(status().isFound());
        mvc.perform(select(plan.getId(), admin, mine.getId(), foreign.getId())).andExpect(status().isNotFound());
        assertThat(selection(plan.getId())).containsExactly(mine.getId());

        mvc.perform(post(base() + "/plans").param("name", "Bad milestone")
                .param("milestoneId", String.valueOf(foreignMs.getId())).with(user(admin)).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get(base() + "/plans/" + foreignPlan.getId()).with(user(admin))).andExpect(status().isNotFound());
        mvc.perform(get(base() + "/milestones/" + foreignMs.getId()).with(user(admin)))
                .andExpect(status().isNotFound());
        mvc.perform(select(foreignPlan.getId(), admin, mine.getId())).andExpect(status().isNotFound());
        mvc.perform(get(base() + "/plans/abc").with(user(admin))).andExpect(status().isNotFound());

        var outsider = fx.principal(fx.user(acme, "pln-outsider@acme.test"));
        mvc.perform(get(base() + "/plans").with(user(outsider))).andExpect(status().isNotFound());
        mvc.perform(get(base() + "/milestones").with(user(outsider))).andExpect(status().isNotFound());
    }

    @Test
    void theMilestoneRollsUpItsPlansAndShowsOverdue() throws Exception {
        TestCase a = newCase(suite, "A");
        TestCase b = newCase(child, "B");
        Milestone ms = milestones.save(new Milestone(project.getId(), "Release 2.4", LocalDate.now().minusDays(1)));
        var lead = as("QA_LEAD");
        mvc.perform(post(base() + "/plans").param("name", "Regression 2.4")
                .param("milestoneId", String.valueOf(ms.getId())).with(user(lead)).with(csrf()))
                .andExpect(status().isFound());
        TestPlan plan = plans.findByProjectIdAndMilestoneIdOrderByIdAsc(project.getId(), ms.getId()).get(0);
        mvc.perform(select(plan.getId(), lead, a.getId(), b.getId())).andExpect(status().isFound());
        plans.save(new TestPlan(project.getId(), "Untied", null));

        var viewer = user(as("VIEWER"));
        mvc.perform(get(base() + "/milestones/" + ms.getId()).with(viewer))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"rollup-plans\">1<")))
                .andExpect(content().string(containsString("id=\"rollup-cases\">2<")))
                .andExpect(content().string(containsString("Regression 2.4")))
                .andExpect(content().string(not(containsString("Untied"))))
                .andExpect(content().string(containsString("Overdue")));
        mvc.perform(get(base() + "/plans").with(viewer)).andExpect(content().string(containsString("Release 2.4")));

        // Ticking "completed" clears overdue; unticking (no parameter) reopens it.
        mvc.perform(post(base() + "/milestones/" + ms.getId()).param("name", "Release 2.4")
                .param("completed", "true").with(user(lead)).with(csrf())).andExpect(status().isFound());
        assertThat(milestones.findByIdAndProjectId(ms.getId(), project.getId()).orElseThrow().isCompleted()).isTrue();
        mvc.perform(get(base() + "/milestones/" + ms.getId()).with(viewer))
                .andExpect(content().string(containsString("Completed")))
                .andExpect(content().string(not(containsString("Overdue"))));
        mvc.perform(post(base() + "/milestones/" + ms.getId()).param("name", "Release 2.4")
                .param("dueDate", "2030-01-01").with(user(lead)).with(csrf())).andExpect(status().isFound());
        Milestone reopened = milestones.findByIdAndProjectId(ms.getId(), project.getId()).orElseThrow();
        assertThat(reopened.isCompleted()).isFalse();
        assertThat(reopened.getDueDate()).isEqualTo(LocalDate.of(2030, 1, 1));
    }

    @Test
    void invalidInputIsRejectedAndNothingIsSaved() throws Exception {
        var admin = as("ADMIN");
        mvc.perform(post(base() + "/plans").param("name", " ").with(user(admin)).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(post(base() + "/milestones").param("name", "").with(user(admin)).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(post(base() + "/milestones").param("name", "Bad date").param("dueDate", "not-a-date")
                .with(user(admin)).with(csrf())).andExpect(status().isBadRequest());
        assertThat(plans.findByProjectIdOrderByIdDesc(project.getId())).isEmpty();
        assertThat(milestones.findByProjectIdOrderByCompletedAscDueDateAscIdAsc(project.getId())).isEmpty();
    }

    @Test
    void hostileNamesAreEscaped() throws Exception {
        var admin = as("ADMIN");
        mvc.perform(post(base() + "/milestones").param("name", "<script>alert(1)</script>")
                .with(user(admin)).with(csrf())).andExpect(status().isFound());
        mvc.perform(post(base() + "/plans").param("name", "<img src=x onerror=y>").with(user(admin)).with(csrf()))
                .andExpect(status().isFound());
        mvc.perform(get(base() + "/plans").with(user(admin)))
                .andExpect(content().string(containsString("&lt;img src=x")))
                .andExpect(content().string(not(containsString("<img src=x"))));
        mvc.perform(get(base() + "/milestones").with(user(admin)))
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert"))));
    }
}
