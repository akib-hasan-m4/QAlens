package com.qalens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.qalens.domain.AppUser;
import com.qalens.domain.Organization;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.OrganizationRepository;
import java.net.URI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** After signing in, the user returns to the page they asked for, but only within their own organisation. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestContainer.class)
class LoginReturnTest {

    private static final String EMAIL = "return@acme.test";
    private static final String HOME = "/o/acme/";

    @Autowired MockMvc mvc;
    @Autowired OrganizationRepository orgs;
    @Autowired AppUserRepository users;
    @Autowired PasswordEncoder encoder;

    private final MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void seed() {
        Organization org = orgs.findBySlug("acme").orElseGet(() -> orgs.save(new Organization("acme", "Acme Corp")));
        // a real organisation whose slug starts with the user's own
        orgs.findBySlug("acme-two").orElseGet(() -> orgs.save(new Organization("acme-two", "Acme Two")));
        if (!users.existsByEmailIgnoreCase(EMAIL)) {
            users.save(new AppUser(org, EMAIL, "Return User", encoder.encode("secret"), true));
        }
    }

    private void visit(MockHttpServletRequestBuilder request) throws Exception {
        assertThat(mvc.perform(request.session(session)).andReturn().getResponse().getRedirectedUrl())
                .endsWith("/login");
    }

    private String login(String password) throws Exception {
        return mvc.perform(post("/login").session(session).with(csrf()).param("email", EMAIL)
                .param("password", password)).andReturn().getResponse().getRedirectedUrl();
    }

    @Test
    void returnsToThePageWithItsQuery() throws Exception {
        visit(get(URI.create("/o/acme/projects/14/defects?q=a%20b&status=NEW")));
        assertThat(login("secret")).isEqualTo("/o/acme/projects/14/defects?q=a%20b&status=NEW");
        assertThat(login("secret")).as("used once").isEqualTo(HOME);
    }

    @Test
    void aWrongPasswordKeepsThePage() throws Exception {
        visit(get("/o/acme/projects/14"));
        assertThat(login("wrong")).isEqualTo("/login?error");
        assertThat(login("secret")).isEqualTo("/o/acme/projects/14");
    }

    @Test
    void anotherOrganisationsPageIsIgnored() throws Exception {
        visit(get("/o/acme-two/projects/1"));
        assertThat(login("secret")).isEqualTo(HOME);
    }

    @Test
    void theHostOfTheFirstRequestIsNotUsed() throws Exception {
        visit(get("/o/acme/projects").with(r -> {
            r.setServerName("evil.test");
            return r;
        }));
        assertThat(login("secret")).isEqualTo("/o/acme/projects");
    }

    @Test
    void anHtmxRequestIsNotRemembered() throws Exception {
        visit(get("/o/acme/projects").header("HX-Request", "true"));
        assertThat(login("secret")).isEqualTo(HOME);
    }

    @Test
    void aFormPostIsNotRemembered() throws Exception {
        visit(post("/o/acme/projects").with(csrf()));
        assertThat(login("secret")).isEqualTo(HOME);
    }
}
