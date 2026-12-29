package com.qalens.repository;

import java.util.OptionalLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Login attempts, counted per email and per address. Plain SQL: counting needs PostgreSQL advisory locks. */
@Repository
public class LoginAttemptStore {

    private final JdbcTemplate jdbc;

    public LoginAttemptStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records an attempt as a failure and returns its id, or returns empty and records nothing when the email or the
     * address has used up its failures. The locks make parallel attempts take turns, so each sees the ones before
     * it. They are always taken email first, then address, so two attempts cannot deadlock.
     */
    @Transactional
    public OptionalLong reserve(String email, String ip, int maxPerEmail, int maxPerIp, long windowSeconds) {
        jdbc.query("select pg_advisory_xact_lock(1201, hashtext(?))", rs -> { }, email);
        jdbc.query("select pg_advisory_xact_lock(1202, hashtext(?))", rs -> { }, ip);
        // clock_timestamp(), not now(): now() is the transaction's start, before any wait for the locks
        Integer byEmail = jdbc.queryForObject("""
                select count(*) from login_attempt
                where email = ? and outcome = 'FAILURE'
                  and created_at > clock_timestamp() - make_interval(secs => ?)
                  and id > coalesce((select max(id) from login_attempt where email = ? and outcome = 'SUCCESS'), 0)""",
                Integer.class, email, windowSeconds, email);
        Integer byIp = jdbc.queryForObject("""
                select count(*) from login_attempt
                where ip = ? and outcome = 'FAILURE'
                  and created_at > clock_timestamp() - make_interval(secs => ?)""",
                Integer.class, ip, windowSeconds);
        if (byEmail >= maxPerEmail || byIp >= maxPerIp) {
            return OptionalLong.empty();
        }
        Long id = jdbc.queryForObject("""
                insert into login_attempt (email, ip, outcome, created_at)
                values (?, ?, 'FAILURE', clock_timestamp()) returning id""", Long.class, email, ip);
        return OptionalLong.of(id);
    }

    @Transactional
    public void markSuccess(long id) {
        jdbc.update("update login_attempt set outcome = 'SUCCESS' where id = ?", id);
    }

    @Transactional
    public int deleteOlderThan(int days) {
        return jdbc.update("delete from login_attempt where created_at < now() - make_interval(days => ?)", days);
    }
}
