-- V006: ShedLock, so each scheduled job runs on one server at a time.
-- Layout required by ShedLock's JdbcTemplateLockProvider. Times come from the database clock.
CREATE TABLE shedlock (
    name       VARCHAR(64)  PRIMARY KEY,
    lock_until TIMESTAMPTZ  NOT NULL,
    locked_at  TIMESTAMPTZ  NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
