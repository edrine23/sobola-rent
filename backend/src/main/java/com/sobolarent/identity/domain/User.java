package com.sobolarent.identity.domain;

import com.sobolarent.platform.security.StaffHierarchy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A person with an account. Email and phone are stored in one spelling only (lower-case email,
 * {@code +256} phone), so uniqueness and lookups are exact; callers normalize before constructing.
 */
@Getter
@Entity
@Table(name = "user_account")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "sobola_id", nullable = false, updatable = false)
    private String sobolaId;

    @Column(name = "first_name", nullable = false)
    private String firstName;

    @Column(name = "last_name", nullable = false)
    private String lastName;

    @Column(name = "email", nullable = false)
    private String email;

    /** Null only for staff without one (M5) or after a recycled number was released. */
    @Column(name = "phone")
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private UserStatus status;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "phone_verified_at")
    private Instant phoneVerifiedAt;

    /** Staff approved this person's national ID (M7, verification module); null when not verified. */
    @Column(name = "identity_verified_at")
    private Instant identityVerifiedAt;

    /** The profile photo, a file of the files module (M6); null when none. */
    @Column(name = "photo_file_id")
    private UUID photoFileId;

    /** Optimistic locking: two concurrent status changes cannot silently overwrite each other. */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "user_role",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_code"))
    private Set<Role> roles = new HashSet<>();

    /** An active account (a member, or the first super admin). */
    public User(UUID id, String sobolaId, String firstName, String lastName, String email, String phone) {
        this.id = Objects.requireNonNull(id, "id");
        this.sobolaId = Objects.requireNonNull(sobolaId, "sobolaId");
        this.firstName = Objects.requireNonNull(firstName, "firstName");
        this.lastName = Objects.requireNonNull(lastName, "lastName");
        this.email = Objects.requireNonNull(email, "email");
        this.phone = phone;
        this.status = UserStatus.ACTIVE;
    }

    /**
     * A staff account created by an admin: {@code INVITED}, with no password until the invitation is
     * accepted. The phone is optional, so a staff member's personal number stays free for their own
     * member account.
     */
    public static User invitedStaff(
            UUID id, String sobolaId, String firstName, String lastName, String email, String phone) {
        User user = new User(id, sobolaId, firstName, lastName, email, phone);
        user.status = UserStatus.INVITED;
        return user;
    }

    public void grant(Role role) {
        roles.add(Objects.requireNonNull(role, "role"));
    }

    /** Replaces every role at once. The caller has checked that it may grant and remove each one. */
    public void replaceRoles(Set<Role> newRoles) {
        if (newRoles.isEmpty()) {
            throw new IllegalArgumentException("An account keeps at least one role");
        }
        roles.clear();
        roles.addAll(newRoles);
    }

    public boolean hasRole(String roleCode) {
        return roles.stream().anyMatch(role -> role.getCode().equals(roleCode));
    }

    /**
     * INVITED to ACTIVE. The invitation link reached this address, so the email counts as verified.
     *
     * @return false when the account is not INVITED (nothing changed)
     */
    public boolean acceptInvitation(Instant at) {
        if (status != UserStatus.INVITED) {
            return false;
        }
        status = UserStatus.ACTIVE;
        markEmailVerified(at);
        return true;
    }

    /** ACTIVE to SUSPENDED. @return false when the account is not ACTIVE (nothing changed) */
    public boolean suspend() {
        if (status != UserStatus.ACTIVE) {
            return false;
        }
        status = UserStatus.SUSPENDED;
        return true;
    }

    /** SUSPENDED to ACTIVE. @return false when the account is not SUSPENDED (nothing changed) */
    public boolean reactivate() {
        if (status != UserStatus.SUSPENDED) {
            return false;
        }
        status = UserStatus.ACTIVE;
        return true;
    }

    /** Any state to DEACTIVATED, for good. @return false when already deactivated */
    public boolean deactivate() {
        if (status == UserStatus.DEACTIVATED) {
            return false;
        }
        status = UserStatus.DEACTIVATED;
        return true;
    }

    /** The network gave the number to someone else: it leaves the account with its verification. */
    public String releasePhone() {
        String released = phone;
        phone = null;
        phoneVerifiedAt = null;
        return released;
    }

    public boolean isStaff() {
        return roles.stream().anyMatch(Role::isStaff);
    }

    /** The most powerful (lowest) level among the staff roles, or {@link StaffHierarchy#NOT_STAFF}. */
    public int staffLevel() {
        return roles.stream()
                .filter(Role::isStaff)
                .mapToInt(Role::getHierarchyLevel)
                .min()
                .orElse(StaffHierarchy.NOT_STAFF);
    }

    public void markEmailVerified(Instant at) {
        if (emailVerifiedAt == null) {
            emailVerifiedAt = Objects.requireNonNull(at, "at");
        }
    }

    public boolean hasPhone() {
        return phone != null;
    }

    /**
     * A code proved {@code target} on {@code channel}. It counts only if that is still the account's
     * address: a code sent before the address changed proves nothing about the new one.
     */
    public boolean markVerified(DeliveryChannel channel, String target, Instant at) {
        Objects.requireNonNull(at, "at");
        if (channel == DeliveryChannel.EMAIL && email.equals(target)) {
            if (emailVerifiedAt == null) {
                emailVerifiedAt = at;
            }
            return true;
        }
        if (channel == DeliveryChannel.SMS && target.equals(phone)) {
            if (phoneVerifiedAt == null) {
                phoneVerifiedAt = at;
            }
            return true;
        }
        return false;
    }

    /** A confirmed change: the code that confirms it was received at the new address, so it is verified. */
    public void changeEmail(String newEmail, Instant at) {
        this.email = Objects.requireNonNull(newEmail, "newEmail");
        this.emailVerifiedAt = Objects.requireNonNull(at, "at");
    }

    /** As {@link #changeEmail}; also adds a phone to an account that had none. */
    /** @return the photo it replaces, for the caller to release; null when there was none */
    public UUID changePhoto(UUID fileId) {
        UUID previous = photoFileId;
        photoFileId = Objects.requireNonNull(fileId, "fileId");
        return previous;
    }

    /** @return the photo removed, for the caller to release; null when there was none */
    public UUID removePhoto() {
        UUID previous = photoFileId;
        photoFileId = null;
        return previous;
    }

    public void changePhone(String newPhone, Instant at) {
        this.phone = Objects.requireNonNull(newPhone, "newPhone");
        this.phoneVerifiedAt = Objects.requireNonNull(at, "at");
    }

    /**
     * Staff verified this person's national ID: the names on the account become the ones printed on
     * the card ({@code givenNames} as first name, {@code surname} as last name).
     */
    public void recordVerifiedIdentity(String givenNames, String surname, Instant at) {
        this.firstName = Objects.requireNonNull(givenNames, "givenNames");
        this.lastName = Objects.requireNonNull(surname, "surname");
        this.identityVerifiedAt = Objects.requireNonNull(at, "at");
    }

    /** The verification was revoked. The names stay as they are. */
    public void clearVerifiedIdentity() {
        this.identityVerifiedAt = null;
    }

    public boolean isIdentityVerified() {
        return identityVerifiedAt != null;
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    public boolean isPhoneVerified() {
        return phoneVerifiedAt != null;
    }

    public Set<Role> getRoles() {
        return Collections.unmodifiableSet(roles);
    }

    public Set<String> roleCodes() {
        return roles.stream().map(Role::getCode).collect(Collectors.toUnmodifiableSet());
    }

    public Set<String> permissions() {
        return roles.stream().flatMap(role -> role.getPermissions().stream()).collect(Collectors.toUnmodifiableSet());
    }
}
