-- M1: login throttling. One row per attempt that was allowed to check a password. The row starts as a FAILURE and
-- becomes a SUCCESS once the password is accepted. email is what was typed, folded to one case, and need not belong
-- to an account. Rows are deleted after qalens.login.keep-days.
CREATE TABLE login_attempt (
    id         BIGSERIAL PRIMARY KEY,
    email      VARCHAR(320) NOT NULL,
    ip         VARCHAR(64)  NOT NULL,
    outcome    VARCHAR(10)  NOT NULL CHECK (outcome IN ('FAILURE', 'SUCCESS')),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_login_attempt_email ON login_attempt (email, id);
CREATE INDEX idx_login_attempt_ip ON login_attempt (ip, created_at);
