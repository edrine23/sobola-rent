package com.sobolarent.identity.config;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.identity.*}, checked at start-up.
 *
 * @param refreshReuseGrace how long a just-rotated refresh token is still accepted (a retry, two
 *     tabs refreshing together); presenting it later revokes the whole session
 * @param staffEmailDomains addresses at these domains cannot self-register
 * @param bootstrapAdmin creates the first super admin when none exists; remove it afterwards
 * @param verificationCodeSecret key of the HMAC under which one-time codes are stored, at least 32
 *     bytes ({@code VERIFICATION_CODE_SECRET})
 * @param staffInvitationUrl the web page where invited staff choose their password; the token is
 *     appended as {@code #token=...} ({@code STAFF_INVITATION_URL})
 */
@ConfigurationProperties(prefix = "app.identity")
public record IdentityProperties(
        Duration refreshReuseGrace,
        List<String> staffEmailDomains,
        BootstrapAdmin bootstrapAdmin,
        String verificationCodeSecret,
        URI staffInvitationUrl) {

    public IdentityProperties {
        refreshReuseGrace = refreshReuseGrace == null ? Duration.ofSeconds(30) : refreshReuseGrace;
        if (refreshReuseGrace.isNegative() || refreshReuseGrace.compareTo(Duration.ofMinutes(2)) > 0) {
            throw new IllegalArgumentException("app.identity.refresh-reuse-grace must be between 0s and 2m");
        }
        staffEmailDomains = staffEmailDomains == null
                ? List.of("sobolarent.com")
                : staffEmailDomains.stream()
                        .map(domain -> domain.trim().toLowerCase(Locale.ROOT))
                        .filter(domain -> !domain.isEmpty())
                        .toList();
        if (bootstrapAdmin != null && !bootstrapAdmin.isConfigured()) {
            bootstrapAdmin = null;
        }
        if (verificationCodeSecret == null || verificationCodeSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("app.identity.verification-code-secret (VERIFICATION_CODE_SECRET) must "
                    + "be at least 32 bytes. Generate one: openssl rand -base64 48");
        }
        if (staffInvitationUrl == null
                || !("https".equals(staffInvitationUrl.getScheme()) || "http".equals(staffInvitationUrl.getScheme()))
                || staffInvitationUrl.getFragment() != null) {
            throw new IllegalArgumentException("app.identity.staff-invitation-url (STAFF_INVITATION_URL) must be an "
                    + "http(s) address without a #fragment, such as https://app.sobolarent.com/staff/invitation");
        }
    }

    @Override
    public String toString() {
        return "IdentityProperties[refreshReuseGrace=" + refreshReuseGrace + ", staffEmailDomains=" + staffEmailDomains
                + ", bootstrapAdmin=" + bootstrapAdmin + ", verificationCodeSecret=***, staffInvitationUrl="
                + staffInvitationUrl + "]";
    }

    public boolean isStaffEmail(String canonicalEmail) {
        String domain = canonicalEmail.substring(canonicalEmail.lastIndexOf('@') + 1);
        return staffEmailDomains.stream().anyMatch(d -> domain.equals(d) || domain.endsWith("." + d));
    }

    /** All five values together; an empty email means "not configured". */
    public record BootstrapAdmin(String email, String password, String firstName, String lastName, String phone) {

        boolean isConfigured() {
            return email != null && !email.isBlank();
        }

        @Override
        public String toString() {
            return "BootstrapAdmin[email=" + email + ", password=***]";
        }
    }
}
