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

import com.qalens.ai.DefectMatcher;
import com.qalens.domain.Defect;
import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import com.qalens.domain.Organization;
import com.qalens.domain.Project;
import com.qalens.repository.AiCallLogRepository;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.DefectRepository;
import com.qalens.repository.DefectTransitionRepository;
import com.qalens.repository.OrgAiSettingRepository;
import com.qalens.repository.OrganizationRepository;
import com.qalens.repository.ProjectRepository;
import com.qalens.repository.RoleRepository;
import com.qalens.repository.UserProjectRoleRepository;
import com.qalens.security.QalensUserDetails;
import java.util.concurrent.atomic.AtomicInteger;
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
 * M11 end to end with the stub's bag-of-words embeddings and its always-"A" decision model: duplicate suggestions
 * while typing, triage by neighbour vote or by the decision model (an org admin's switch), filing as a duplicate
 * through the lifecycle rules, applying a suggestion, and who may do what. Embedding on save is off here so each
 * test embeds exactly the defects it seeds.
 */
@SpringBootTest(properties = {"qalens.ai.provider=stub", "qalens.duplicates.embed-on-save=false",
        "qalens.duplicates.min-similarity=0.4"})
@AutoConfigureMockMvc
@Import(PostgresTestContainer.class)
class DuplicateTriageTest {

    private static final AtomicInteger PROJECTS = new AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired OrganizationRepository orgs;
    @Autowired AppUserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired RoleRepository roles;
    @Autowired UserProjectRoleRepository memberships;
    @Autowired DefectRepository defects;
    @Autowired DefectTransitionRepository transitions;
    @Autowired OrgAiSettingRepository aiSettings;
    @Autowired AiCallLogRepository aiCalls;
    @Autowired DefectMatcher matcher;
    @Autowired PasswordEncoder encoder;

    private TestFixtures fx;
    private Organization org;
    private Project project;
    private Project other;
    private Defect expiredCard;
    private Defect expiredCardAgain;
    private Defect wishlist;

    @BeforeEach
    void seed() {
        fx = new TestFixtures(orgs, users, projects, roles, memberships, encoder);
        org = fx.org("m11");
        aiSettings.findByOrgId(org.getId()).ifPresent(aiSettings::delete);
        int n = PROJECTS.incrementAndGet();
        project = fx.project(org, "DT" + n);
        other = fx.project(org, "DX" + n);
        Long reporter = as("TESTER").getId();
        expiredCard = defect(project, reporter, "Expired card returns server error at checkout",
                "Paying with an expired card shows a server error page", DefectSeverity.HIGH, DefectPriority.HIGH,
                "Checkout");
        expiredCardAgain = defect(project, reporter, "Checkout server error when the card is expired",
                "Server error page after entering an expired card", DefectSeverity.HIGH, DefectPriority.URGENT,
                "Checkout");
        wishlist = defect(project, reporter, "Wishlist share link opens an empty page",
                "Sharing a wishlist by link shows nothing", DefectSeverity.LOW, DefectPriority.LOW, "Wishlist");
        defect(other, reporter, "Expired card returns server error at checkout", "Same text, other project",
                DefectSeverity.CRITICAL, DefectPriority.URGENT, "Elsewhere");
    }

    private Defect defect(Project in, Long reporter, String title, String description, DefectSeverity severity,
                          DefectPriority priority, String component) {
        Defect d = new Defect(in.getId(), reporter);
        d.edit(title, description, severity, priority, component, null, null);
        d = defects.save(d);
        matcher.embed(in.getId(), d.getId(), title, description);
        return d;
    }

    private QalensUserDetails as(String role) {
        var u = fx.user(org, "m11-" + role.toLowerCase() + "@m11.test");
        fx.grant(u, project, role);
        fx.grant(u, other, role);
        return fx.principal(u);
    }

    private QalensUserDetails admin() {
        var u = fx.orgAdmin(fx.user(org, "m11-orgadmin@m11.test"));
        fx.grant(u, project, "ADMIN");
        return fx.principal(u);
    }

    private String base() {
        return "/o/m11/projects/" + project.getId() + "/defects";
    }

    private MockHttpServletRequestBuilder typing(QalensUserDetails p, String title, String description) {
        return post(base() + "/suggestions").param("title", title).param("description", description)
                .with(user(p)).with(csrf());
    }

    @Test
    void similarDefectsOfTheSameProjectAppearWhileTyping() throws Exception {
        mvc.perform(typing(as("TESTER"), "Expired card gives a server error", "at checkout"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"dup-" + expiredCard.getId() + "\"")))
                .andExpect(content().string(containsString("id=\"dup-" + expiredCardAgain.getId() + "\"")))
                .andExpect(content().string(not(containsString("id=\"dup-" + wishlist.getId() + "\""))))
                .andExpect(content().string(not(containsString("Elsewhere"))))
                .andExpect(content().string(containsString("data-mark-duplicate")));
        assertThat(aiCalls.findAll()).anyMatch(c -> "DUPLICATE_SEARCH".equals(c.getFeature())
                && project.getId().equals(c.getProjectId()));
    }

    @Test
    void tooLittleTextDoesNotSearch() throws Exception {
        long before = aiCalls.count();
        mvc.perform(typing(as("TESTER"), "Card", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("suggest-hint")));
        assertThat(aiCalls.count()).isEqualTo(before);
    }

    @Test
    void theNeighbourVoteSuggestsTriageByDefault() throws Exception {
        mvc.perform(typing(as("TESTER"), "Expired card gives a server error", "at checkout"))
                .andExpect(content().string(containsString("Neighbour vote")))
                .andExpect(content().string(containsString("data-use-field=\"severity\" data-use-value=\"HIGH\"")))
                .andExpect(content().string(containsString("data-use-field=\"component\" data-use-value=\"Checkout\"")))
                .andExpect(content().string(not(containsString("AI decision"))));
    }

    @Test
    void anOrgAdminSwitchesTriageToTheDecisionModel() throws Exception {
        mvc.perform(post("/o/m11/admin/ai/triage").param("enabled", "true").with(user(admin())).with(csrf()))
                .andExpect(status().isFound());
        assertThat(aiSettings.findByOrgId(org.getId()).orElseThrow().isTriageAiEnabled()).isTrue();
        // the stub decision model always answers "A", the first option: Low
        mvc.perform(typing(as("TESTER"), "Expired card gives a server error", "at checkout"))
                .andExpect(content().string(containsString("AI decision")))
                .andExpect(content().string(containsString("data-use-field=\"severity\" data-use-value=\"LOW\"")))
                .andExpect(content().string(containsString("Chosen by stub-decision")));
        assertThat(aiCalls.findAll()).anyMatch(c -> "TRIAGE_DECISION".equals(c.getFeature()));
        mvc.perform(get("/o/m11/admin/ai").with(user(admin())))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("tev1:0.8b")));
    }

    @Test
    void onlyOrgAdminsSeeOrChangeTheAiSettings() throws Exception {
        QalensUserDetails lead = as("QA_LEAD");
        mvc.perform(get("/o/m11/admin/ai").with(user(lead))).andExpect(status().isForbidden());
        mvc.perform(post("/o/m11/admin/ai/triage").param("enabled", "true").with(user(lead)).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(aiSettings.findByOrgId(org.getId())).isEmpty();
    }

    @Test
    void viewersGetNoSuggestions() throws Exception {
        mvc.perform(typing(as("VIEWER"), "Expired card gives a server error", "at checkout"))
                .andExpect(status().isForbidden());
        mvc.perform(post(base() + "/" + expiredCard.getId() + "/suggestions").with(user(as("VIEWER"))).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void aFiledDefectNeverSuggestsItselfAndCanBeMarkedFromTheList() throws Exception {
        mvc.perform(post(base() + "/" + expiredCard.getId() + "/suggestions").with(user(as("QA_LEAD"))).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("id=\"dup-" + expiredCard.getId() + "\""))))
                .andExpect(content().string(containsString("id=\"dup-" + expiredCardAgain.getId() + "\"")))
                .andExpect(content().string(containsString("Mark as duplicate of D" + expiredCardAgain.getId())));
    }

    @Test
    void filingAsADuplicateGoesThroughTheLifecycle() throws Exception {
        mvc.perform(post(base()).param("title", "Expired card server error").param("severity", "HIGH")
                        .param("priority", "HIGH").param("duplicateOfId", expiredCard.getId().toString())
                        .with(user(as("TESTER"))).with(csrf()))
                .andExpect(status().isFound())
                .andExpect(flash().attribute("notice", "Defect filed as a duplicate."));
        Defect filed = newest();
        assertThat(filed.getStatus()).isEqualTo(DefectStatus.DUPLICATE);
        assertThat(filed.getDuplicateOfId()).isEqualTo(expiredCard.getId());
        assertThat(transitions.findHistory(filed.getId())).singleElement()
                .satisfies(t -> assertThat(t.getComment()).contains("duplicate suggestions"));
    }

    @Test
    void aRoleThatMayNotMarkDuplicatesFilesNothing() throws Exception {
        long before = defects.count();
        mvc.perform(post(base()).param("title", "Expired card server error").param("severity", "HIGH")
                        .param("priority", "HIGH").param("duplicateOfId", expiredCard.getId().toString())
                        .with(user(as("DEVELOPER"))).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(defects.count()).isEqualTo(before);
        mvc.perform(typing(as("DEVELOPER"), "Expired card gives a server error", "at checkout"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("data-mark-duplicate"))));
    }

    @Test
    void aDuplicateOfADefectInAnotherProjectIsRefused() throws Exception {
        Defect foreign = defects.findAll().stream().filter(d -> d.getProjectId().equals(other.getId()))
                .findFirst().orElseThrow();
        mvc.perform(post(base()).param("title", "Expired card server error").param("severity", "HIGH")
                        .param("priority", "HIGH").param("duplicateOfId", foreign.getId().toString())
                        .with(user(as("TESTER"))).with(csrf()))
                .andExpect(status().isBadRequest());
        assertThat(defects.findAll()).noneMatch(d -> d.getProjectId().equals(project.getId())
                && d.getTitle().equals("Expired card server error"));
    }

    @Test
    void applyingASuggestionChangesOnlyThatField() throws Exception {
        mvc.perform(post(base() + "/" + wishlist.getId() + "/triage").param("priority", "URGENT")
                        .with(user(as("QA_LEAD"))).with(csrf()))
                .andExpect(status().isFound())
                .andExpect(flash().attribute("notice", "Triage suggestion applied."));
        Defect d = defects.findByIdAndProjectId(wishlist.getId(), project.getId()).orElseThrow();
        assertThat(d.getPriority()).isEqualTo(DefectPriority.URGENT);
        assertThat(d.getSeverity()).isEqualTo(DefectSeverity.LOW);
        assertThat(d.getComponent()).isEqualTo("Wishlist");
        assertThat(d.getStatus()).isEqualTo(DefectStatus.NEW);
        mvc.perform(post(base() + "/" + wishlist.getId() + "/triage").param("severity", "CRITICAL")
                        .with(user(as("VIEWER"))).with(csrf()))
                .andExpect(status().isForbidden());
    }

    private Defect newest() {
        return defects.findAll().stream().filter(d -> d.getProjectId().equals(project.getId()))
                .max((a, b) -> Long.compare(a.getId(), b.getId())).orElseThrow();
    }
}
