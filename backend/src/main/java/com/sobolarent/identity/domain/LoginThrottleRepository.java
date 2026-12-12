package com.sobolarent.identity.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoginThrottleRepository extends JpaRepository<LoginThrottle, String> {

    /**
     * Step 1 of "insert, then lock": make sure the row exists. {@code ON CONFLICT DO NOTHING} makes
     * two simultaneous first failures safe: one inserts, the other does nothing, no exception.
     */
    @Modifying
    @Query(value = """
                    INSERT INTO login_throttle (identifier_hash, failed_attempts, window_started, lock_count)
                    VALUES (:hash, 0, :now, 0)
                    ON CONFLICT (identifier_hash) DO NOTHING""", nativeQuery = true)
    void insertIfAbsent(@Param("hash") String identifierHash, @Param("now") Instant now);

    /** Step 2: lock the row ({@code SELECT ... FOR UPDATE}) so concurrent failures count one by one. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from LoginThrottle t where t.identifierHash = :hash")
    Optional<LoginThrottle> findForUpdate(@Param("hash") String identifierHash);
}
