package com.sobolarent.platform.support;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A named lock in Postgres with no row behind it, held until the current transaction ends.
 *
 * <p>Use it to make "count, then insert" rules safe when two requests arrive at once, where there
 * is no single row to lock with {@code SELECT ... FOR UPDATE}: "at most two super admins", "a plan
 * allows at most 20 units". A second transaction asking for the same name waits for the first.
 *
 * <p>Names are hashed to a 64-bit key, so pick distinctive ones such as {@code identity.super-admins}.
 * A hash clash would only make two unrelated rules wait for each other, never break them.
 */
@Component
public class AdvisoryLocks {

    private final JdbcClient jdbc;

    AdvisoryLocks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Blocks until this transaction holds the lock. JpaTransactionManager gives JDBC the same
     * connection as JPA, so the lock belongs to the surrounding transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(String name) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")
                .param(name)
                .query(resultSet -> {});
    }
}
