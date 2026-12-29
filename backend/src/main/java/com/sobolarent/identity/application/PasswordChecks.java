package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.User;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.validation.PasswordPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * The password rules that need the account. The general policy (length, common passwords) is
 * already checked on the request by {@code @StrongPassword}. All of this is bcrypt work, so callers
 * run it BEFORE opening a transaction.
 */
@Component
class PasswordChecks {

    private final PasswordEncoder passwordEncoder;
    private final LoginThrottling throttling;

    PasswordChecks(PasswordEncoder passwordEncoder, LoginThrottling throttling) {
        this.passwordEncoder = passwordEncoder;
        this.throttling = throttling;
    }

    /**
     * Re-authentication of a signed-in user. Throttled like sign-in, per account, so a stolen
     * access token cannot be used to guess the password behind it.
     */
    void requireCurrentPassword(UUID userId, String presented, String currentHash) {
        String key = "reauth:" + userId;
        throttling.requireNotLocked(key);
        if (!passwordEncoder.matches(presented, currentHash)) {
            throttling.recordFailure(key);
            throw new ApiException.BusinessRuleViolation(
                    IdentityErrorCode.CURRENT_PASSWORD_INCORRECT, "Your current password is incorrect.");
        }
        throttling.recordSuccess(key);
    }

    /** Checks a new password for an existing account and returns its hash. */
    String hashNewPassword(User user, String newPassword, String currentHash) {
        requireNotPersonal(
                newPassword,
                personalDetails(user.getFirstName(), user.getLastName(), user.getEmail(), user.getPhone()));
        if (passwordEncoder.matches(newPassword, currentHash)) {
            throw new ApiException.BusinessRuleViolation(
                    IdentityErrorCode.PASSWORD_REUSED, "Choose a password different from your current one.");
        }
        return passwordEncoder.encode(newPassword);
    }

    /** Checks the first password of an account that has none yet (an invited staff member) and hashes it. */
    String hashFirstPassword(User user, String password) {
        requireNotPersonal(
                password, personalDetails(user.getFirstName(), user.getLastName(), user.getEmail(), user.getPhone()));
        return passwordEncoder.encode(password);
    }

    static void requireNotPersonal(String password, List<String> personalDetails) {
        if (PasswordPolicy.violations(password, personalDetails)
                .contains(PasswordPolicy.Violation.CONTAINS_PERSONAL_DETAIL)) {
            throw new ApiException.BusinessRuleViolation(
                    IdentityErrorCode.PASSWORD_TOO_PERSONAL,
                    "Your password must not contain your name, email or phone number.");
        }
    }

    /** Names, email and the last nine digits of the phone (how people write their own number). */
    static List<String> personalDetails(String firstName, String lastName, String email, String phone) {
        List<String> details = new ArrayList<>(List.of(firstName, lastName, email));
        if (phone != null && phone.length() >= 9) {
            details.add(phone.substring(phone.length() - 9));
        }
        return details;
    }
}
