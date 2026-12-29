package com.qalens.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

import com.qalens.domain.AppUser;
import com.qalens.domain.Organization;
import com.qalens.repository.AppUserRepository;
import com.qalens.repository.OrganizationRepository;
import com.qalens.security.LoginThrottle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

/** Each test uses its own accounts and addresses, because the counts are shared through the database. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestContainer.class)
class LoginThrottleTest {

    private static final String HOME = "/o/acme/";
    private static final String ERROR = "/login?error";
    private static final String LOCKED = "/login?locked";
    private static final AtomicInteger NEXT = new AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired OrganizationRepository orgs;
    @Autowired AppUserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired LoginThrottle throttle;

    private final String ip = newIp();

    private static String newIp() {
        return "10.9.0." + NEXT.incrementAndGet();
    }

    private String account() {
        Organization org = orgs.findBySlug("acme").orElseGet(() -> orgs.save(new Organization("acme", "Acme Corp")));
        String email = "throttle-" + NEXT.incrementAndGet() + "@acme.test";
        users.save(new AppUser(org, email, "Throttle User", encoder.encode("secret"), true));
        return email;
    }

    private String login(String email, String password, String from) throws Exception {
        return mvc.perform(post("/login").with(csrf()).with(r -> {
            r.setRemoteAddr(from);
            return r;
        }).param("email", email).param("password", password)).andReturn().getResponse().getRedirectedUrl();
    }

    private void fail(String email, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            assertThat(login(email, "wrong", ip)).isEqualTo(ERROR);
        }
    }

    @Test
    void fiveFailuresBlockTheEmailEvenWithTheRightPasswordAndFromAnotherAddress() throws Exception {
        String email = account();
        fail(email, 5);
        assertThat(login(email, "secret", ip)).isEqualTo(LOCKED);
        assertThat(login(email, "secret", newIp())).isEqualTo(LOCKED);
        assertThat(login(account(), "secret", ip)).isEqualTo(HOME);
    }

    @Test
    void anotherSpellingOfTheEmailSharesTheCount() throws Exception {
        String email = account();
        fail(email, 5);
        assertThat(login("  " + email.toUpperCase() + " ", "secret", ip)).isEqualTo(LOCKED);
        // the long s upper-cases to S, so the account lookup accepts it
        assertThat(login(email.replace("test", "te\u017Ft"), "secret", ip)).isEqualTo(LOCKED);
    }

    @Test
    void theBlockEndsWhenTheFailuresAgeOutAndRefusedAttemptsDoNotExtendIt() throws Exception {
        String email = account();
        fail(email, 5);
        assertThat(login(email, "wrong", ip)).isEqualTo(LOCKED);
        assertThat(jdbc.queryForObject("select count(*) from login_attempt where email = ?", Integer.class, email))
                .isEqualTo(5);
        jdbc.update("update login_attempt set created_at = created_at - interval '11 minutes' where email = ?", email);
        assertThat(login(email, "secret", ip)).isEqualTo(HOME);
    }

    @Test
    void aSuccessfulLoginResetsTheEmailCount() throws Exception {
        String email = account();
        fail(email, 4);
        assertThat(login(email, "secret", ip)).isEqualTo(HOME);
        fail(email, 5);
        assertThat(login(email, "secret", ip)).isEqualTo(LOCKED);
    }

    @Test
    void anUnknownEmailIsBlockedJustLikeAKnownOne() throws Exception {
        fail("nobody-throttled@acme.test", 5);
        assertThat(login("nobody-throttled@acme.test", "wrong", ip)).isEqualTo(LOCKED);
    }

    @Test
    void thirtyFailuresBlockTheAddressAndASuccessDoesNotResetIt() throws Exception {
        String email = account();
        for (int i = 0; i < 30; i++) {
            if (i == 20) {
                assertThat(login(email, "secret", ip)).isEqualTo(HOME);
            }
            assertThat(login("spray-" + i + "@acme.test", "wrong", ip)).isEqualTo(ERROR);
        }
        assertThat(login(email, "secret", ip)).isEqualTo(LOCKED);
        assertThat(login(email, "secret", newIp())).isEqualTo(HOME);
    }

    @Test
    void parallelGuessesStayWithinTheLimit() throws Exception {
        String email = account();
        List<Callable<String>> guesses = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            guesses.add(() -> login(email, "wrong", ip));
        }
        List<String> results = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            for (Future<String> f : pool.invokeAll(guesses)) {
                results.add(f.get());
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(Collections.frequency(results, ERROR)).isEqualTo(5);
        assertThat(Collections.frequency(results, LOCKED)).isEqualTo(15);
    }

    @Test
    void theLoginPageExplainsTheBlock() throws Exception {
        mvc.perform(get("/login").param("locked", "")).andExpect(content().string(containsString("Too many attempts")));
    }

    @Test
    void cleanupDeletesOnlyOldAttempts() throws Exception {
        String old = "old-attempt@acme.test";
        String recent = "recent-attempt@acme.test";
        fail(old, 1);
        fail(recent, 1);
        jdbc.update("update login_attempt set created_at = now() - interval '31 days' where email = ?", old);
        throttle.deleteOld();
        assertThat(jdbc.queryForList("select email from login_attempt where email in (?, ?)", String.class, old, recent))
                .containsExactly(recent);
    }
}
