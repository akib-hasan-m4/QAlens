package com.qalens.security;

import com.qalens.repository.LoginAttemptStore;
import java.time.Duration;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Limits password guessing per email and per address. An attempt counts as a failure from the moment it starts, so
 * parallel guesses cannot pass the limit together. Refused attempts are not counted, so a block always ends.
 */
@Service
public class LoginThrottle {

    private static final Logger log = LoggerFactory.getLogger(LoginThrottle.class);

    private final LoginAttemptStore attempts;
    private final int maxPerEmail;
    private final int maxPerIp;
    private final Duration window;
    private final int keepDays;

    public LoginThrottle(LoginAttemptStore attempts,
                         @Value("${qalens.login.max-failures-per-email:5}") int maxPerEmail,
                         @Value("${qalens.login.max-failures-per-ip:30}") int maxPerIp,
                         @Value("${qalens.login.window:10m}") Duration window,
                         @Value("${qalens.login.keep-days:30}") int keepDays) {
        this.attempts = attempts;
        this.maxPerEmail = maxPerEmail;
        this.maxPerIp = maxPerIp;
        this.window = window;
        this.keepDays = keepDays;
    }

    /** The id of the counted attempt, or empty when the caller has to wait. */
    public OptionalLong begin(String email, String ip) {
        String address = cut(ip, 64);
        OptionalLong id = attempts.reserve(key(email), address, maxPerEmail, maxPerIp, window.toSeconds());
        if (id.isEmpty()) {
            log.warn("Login refused: too many failures (address {})", address);
        }
        return id;
    }

    public void succeeded(long attemptId) {
        attempts.markSuccess(attemptId);
    }

    /** Runs a minute after start-up and then daily, so a server that is restarted often still cleans up. */
    @Scheduled(initialDelay = 1, fixedDelay = 24 * 60, timeUnit = TimeUnit.MINUTES)
    public void deleteOld() {
        attempts.deleteOlderThan(keepDays);
    }

    /**
     * One key for every spelling the account lookup treats as equal. The lookup compares in upper case, where for
     * example a dotless i equals I, so lower-casing alone would give such spellings a fresh allowance.
     */
    static String key(String email) {
        String typed = email == null ? "" : email.replace("\0", "").trim();
        return cut(typed.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT), 320);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
