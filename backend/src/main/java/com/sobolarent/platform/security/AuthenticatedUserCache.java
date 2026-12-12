package com.sobolarent.platform.security;

import java.util.Optional;
import java.util.UUID;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A short-lived cache of user snapshots, read on every signed-in request so the database is not
 * hit each time.
 *
 * <p>Today: {@link CaffeineAuthenticatedUserCache}, in this server's memory. With several servers,
 * a change applies everywhere within the cache time (60 seconds); a shared implementation (Redis)
 * can then replace this interface without touching callers.
 */
public interface AuthenticatedUserCache {

    Optional<AuthenticatedUser> get(UUID userId);

    void evict(UUID userId);

    /**
     * Call after changing anything the snapshot holds (status, roles, permissions, password, token
     * cut-off). Inside a transaction the eviction waits for the commit, so a concurrent request
     * cannot re-cache the old state in the gap, and a rollback evicts nothing.
     */
    default void evictAfterCommit(UUID userId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evict(userId);
                }
            });
        } else {
            evict(userId);
        }
    }
}
