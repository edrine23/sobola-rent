package com.sobolarent.identity.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * A named bundle of permissions. Reference data: seeded and changed by migrations only (the app's
 * database role cannot write these tables), hence {@link Immutable}.
 */
@Getter
@Entity
@Immutable
@Table(name = "role")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Role {

    /** Everyone who signs up. Being a tenant is a tenancy, never a role. */
    public static final String MEMBER = "MEMBER";

    public static final String SUPER_ADMIN = "SUPER_ADMIN";

    /** At most this many live (not deactivated) super admins. */
    public static final int MAX_SUPER_ADMINS = 2;

    @Id
    @Column(name = "code", nullable = false, updatable = false)
    private String code;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description", nullable = false)
    private String description;

    /** Lower means more power (SUPER_ADMIN = 0). */
    @Column(name = "hierarchy_level", nullable = false)
    private int hierarchyLevel;

    @Column(name = "staff", nullable = false)
    private boolean staff;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "role_permission", joinColumns = @JoinColumn(name = "role_code"))
    @Column(name = "permission_code", nullable = false)
    private Set<String> permissions = new HashSet<>();

    public Set<String> getPermissions() {
        return Collections.unmodifiableSet(permissions);
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof Role role && code.equals(role.code));
    }

    @Override
    public int hashCode() {
        return code.hashCode();
    }
}
