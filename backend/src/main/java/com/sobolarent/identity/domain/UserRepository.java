package com.sobolarent.identity.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    Optional<User> findByPhone(String phone);

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    boolean existsBySobolaId(String sobolaId);

    boolean existsByRolesCode(String roleCode);

    /** The account with its roles and their permissions, in one query. */
    @EntityGraph(attributePaths = {"roles", "roles.permissions"})
    Optional<User> findWithRolesById(UUID id);

    @EntityGraph(attributePaths = {"roles"})
    Optional<User> findWithRolesBySobolaId(String sobolaId);

    @EntityGraph(attributePaths = {"roles"})
    Optional<User> findWithRolesByEmail(String email);

    @EntityGraph(attributePaths = {"roles"})
    Optional<User> findWithRolesByPhone(String phone);

    /** Accounts holding a role, deactivated ones excepted (the super admin cap). */
    @Query("""
            select count(distinct u) from User u join u.roles r
            where r.code = :roleCode
              and u.status <> com.sobolarent.identity.domain.UserStatus.DEACTIVATED
            """)
    long countLiveHolders(@Param("roleCode") String roleCode);

    /**
     * Staff accounts, one page. No fetch join: paging a collection fetch would happen in memory. The
     * roles load lazily, inside the caller's transaction.
     */
    @Query(
            value = "select u from User u where exists (select 1 from u.roles r where r.staff = true)",
            countQuery = "select count(u) from User u where exists (select 1 from u.roles r where r.staff = true)")
    Page<User> findStaff(Pageable pageable);

    /** Active accounts holding no staff role, in id order (UUIDv7: oldest first), after {@code cursor}. */
    @Query(value = """
                    SELECT u.* FROM user_account u
                     WHERE u.status = 'ACTIVE' AND u.id > :cursor
                       AND NOT EXISTS (SELECT 1 FROM user_role ur JOIN role r ON r.code = ur.role_code
                                        WHERE ur.user_id = u.id AND r.staff)
                     ORDER BY u.id
                     LIMIT :limit
                    """, nativeQuery = true)
    List<User> findActiveMembersAfter(@Param("cursor") UUID cursor, @Param("limit") int limit);
}
