package com.qalens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qalens.domain.AppUser;
import com.qalens.domain.Organization;
import com.qalens.domain.Project;
import com.qalens.ingest.IngestException;
import com.qalens.ingest.IngestOutcome;
import com.qalens.ingest.IngestRequest;
import com.qalens.ingest.IngestService;
import com.qalens.ingest.ReadOptions;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.OrganizationRepository;
import com.qalens.repository.ProjectRepository;
import com.qalens.repository.RoleRepository;
import com.qalens.repository.UserProjectRoleRepository;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Dataset import (M10) end to end on PostgreSQL: projects and rows created, re-runs create nothing, duplicates and
 * evaluation pairs, the history entry that accounts for an imported status (rule 3), the run record, and who can see
 * the import history.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestContainer.class)
class IngestTest {

    private static final Path FIXTURES = Path.of("src/test/resources/ingest");

    @Autowired MockMvc mvc;
    @Autowired IngestService ingest;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrganizationRepository orgs;
    @Autowired AppUserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired RoleRepository roles;
    @Autowired UserProjectRoleRepository memberships;
    @Autowired PasswordEncoder encoder;

    TestFixtures fx;
    Organization org;
    AppUser owner;

    @BeforeEach
    void setUp() {
        fx = new TestFixtures(orgs, users, projects, roles, memberships, encoder);
        org = fx.org("ingest");
        owner = fx.orgAdmin(fx.user(org, "owner@ingest.test"));
    }

    private IngestOutcome run(String source, String folder) {
        return ingest.run(new IngestRequest(source, FIXTURES.resolve(folder), "ingest", "owner@ingest.test",
                ReadOptions.all()));
    }

    private Long projectId(String sourceRef) {
        return jdbc.queryForObject("select id from project where org_id = ? and source_ref = ?", Long.class,
                org.getId(), sourceRef);
    }

    private Map<String, Object> defect(String sourceRef) {
        return jdbc.queryForMap("select * from defect where source_ref = ?", sourceRef);
    }

    @Test
    void gitBugsImportCreatesAProjectItsDefectsAndTheEvaluationPairs() {
        IngestOutcome first = run("gitbugs", "gitbugs");
        Long projectId = projectId("gitbugs:alpha");
        assertThat(jdbc.queryForObject("select count(*) from defect where project_id = ?", Integer.class, projectId))
                .isEqualTo(8);
        assertThat(first.rowsRead()).isEqualTo(9);
        assertThat(first.rejected()).isEqualTo(1);

        // the owner can open the project
        assertThat(jdbc.queryForObject("select r.name from user_project_role m join role r on r.id = m.role_id "
                + "where m.user_id = ? and m.project_id = ?", String.class, owner.getId(), projectId))
                .isEqualTo("ADMIN");

        // 102 duplicates 101; imported status explained in the history
        Map<String, Object> dup = defect("gitbugs:alpha:102");
        Map<String, Object> original = defect("gitbugs:alpha:101");
        assertThat(dup.get("status")).isEqualTo("DUPLICATE");
        assertThat(dup.get("duplicate_of_id")).isEqualTo(original.get("id"));
        assertThat(jdbc.queryForObject("select comment from defect_transition where defect_id = ?", String.class,
                dup.get("id"))).startsWith("Imported as Duplicate from gitbugs:alpha:102 (Resolved / Duplicate)");
        // NEW needs no history entry
        assertThat(jdbc.queryForObject("select count(*) from defect_transition where defect_id = ?", Integer.class,
                defect("gitbugs:alpha:103").get("id"))).isZero();
        // original creation date kept
        assertThat(original.get("created_at").toString()).startsWith("2021-01-01");

        assertThat(jdbc.queryForList("select split from dataset_duplicate_pair p join defect d on d.id = p.defect_id "
                + "where d.project_id = ? order by split", String.class, projectId)).containsExactly("TEST", "TRAIN");

        // reported by the import account, which cannot sign in
        Map<String, Object> importer = jdbc.queryForMap("select * from app_user where id = ?", dup.get("reporter_id"));
        assertThat(importer.get("display_name")).isEqualTo("Dataset import");
        assertThat(importer.get("is_active")).isEqualTo(false);
    }

    @Test
    void runningTheSameImportAgainCreatesNothing() {
        run("gitbugs", "gitbugs");
        Long projectId = projectId("gitbugs:alpha");
        int defects = jdbc.queryForObject("select count(*) from defect where project_id = ?", Integer.class, projectId);
        int transitions = jdbc.queryForObject("select count(*) from defect_transition t join defect d "
                + "on d.id = t.defect_id where d.project_id = ?", Integer.class, projectId);

        IngestOutcome again = run("gitbugs", "gitbugs");
        assertThat(again.created()).isZero();
        assertThat(again.skipped()).isEqualTo(8);
        assertThat(again.details().projects().get(0).projectCreated()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from project where org_id = ? and source_ref = ?",
                Integer.class, org.getId(), "gitbugs:alpha")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from defect where project_id = ?", Integer.class, projectId))
                .isEqualTo(defects);
        assertThat(jdbc.queryForObject("select count(*) from defect_transition t join defect d "
                + "on d.id = t.defect_id where d.project_id = ?", Integer.class, projectId)).isEqualTo(transitions);
        assertThat(jdbc.queryForObject("select status from import_run where id = ?", String.class, again.runId()))
                .isEqualTo("SUCCEEDED");
    }

    @Test
    void eclipseAndPureImportsCreateTheirProjects() {
        run("eclipse", "msr2013/eclipse");
        Map<String, Object> bug = defect("eclipse:1");
        assertThat(bug.get("project_id")).isEqualTo(projectId("msr2013:eclipse:platform"));
        assertThat(bug.get("severity")).isEqualTo("HIGH");
        assertThat(bug.get("component")).isEqualTo("Compare");

        IngestOutcome pure = run("pure", "pure");
        assertThat(pure.created()).isEqualTo(3);
        Map<String, Object> req = jdbc.queryForMap("select * from requirement where source_ref = 'pure:tiny:1'");
        assertThat(req.get("ext_key")).isEqualTo("REQ-1");
        assertThat(req.get("status")).isEqualTo("APPROVED");
        assertThat(req.get("project_id")).isEqualTo(projectId("pure:tiny"));
    }

    @Test
    void badRequestsAreRefusedAndAFailedReadIsRecorded() {
        assertThatThrownBy(() -> ingest.run(new IngestRequest("nope", FIXTURES, "ingest", "owner@ingest.test",
                ReadOptions.all()))).isInstanceOf(IngestException.class).hasMessageContaining("Unknown source");
        assertThatThrownBy(() -> ingest.run(new IngestRequest("gitbugs", FIXTURES, "no-such-org", "x@y.z",
                ReadOptions.all()))).isInstanceOf(IngestException.class);
        AppUser stranger = fx.user(fx.org("other-ingest"), "stranger@other.test");
        assertThatThrownBy(() -> ingest.run(new IngestRequest("gitbugs", FIXTURES, "ingest", stranger.getEmail(),
                ReadOptions.all()))).isInstanceOf(IngestException.class).hasMessageContaining("owner");

        assertThatThrownBy(() -> run("gitbugs", "does-not-exist")).isInstanceOf(IngestException.class);
        assertThat(jdbc.queryForObject("select status from import_run where org_id = ? order by id desc limit 1",
                String.class, org.getId())).isEqualTo("FAILED");
    }

    @Test
    void onlyOrganisationAdminsSeeTheirOwnImports() throws Exception {
        run("gitbugs", "gitbugs");
        mvc.perform(get("/o/ingest/admin/imports").with(user(fx.principal(owner))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Alpha (GitBugs)")))
                .andExpect(content().string(containsString("Resolved / Fixed → RESOLVED")));

        AppUser member = fx.user(org, "member@ingest.test");
        mvc.perform(get("/o/ingest/admin/imports").with(user(fx.principal(member))))
                .andExpect(status().isForbidden());

        Organization other = fx.org("ingest-other");
        AppUser otherAdmin = fx.orgAdmin(fx.user(other, "admin@ingest-other.test"));
        mvc.perform(get("/o/ingest-other/admin/imports").with(user(fx.principal(otherAdmin))))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Alpha (GitBugs)"))));
    }

    @Test
    void importedDefectsShowWhereTheyCameFrom() throws Exception {
        run("gitbugs", "gitbugs");
        Long projectId = projectId("gitbugs:alpha");
        Object id = defect("gitbugs:alpha:101").get("id");
        mvc.perform(get("/o/ingest/projects/" + projectId + "/defects/" + id).with(user(fx.principal(owner))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("gitbugs:alpha:101")));
    }
}
