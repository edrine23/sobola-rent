package com.sobolarent.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** The plain rules behind the security set-up: endpoint rules, permissions, hierarchy, token cut-off. */
class SecurityRulesTest {

    private static final List<PublicEndpoints.Endpoint> PUBLIC =
            List.of(PublicEndpoints.Endpoint.post("/api/v1/auth/login"), PublicEndpoints.Endpoint.any("/error"));

    private static EndpointSecurityRules.Endpoint endpoint(HttpMethod method, String path, String preAuthorize) {
        return new EndpointSecurityRules.Endpoint(
                "TestController#" + path, method == null ? Set.of() : Set.of(method), Set.of(path), preAuthorize);
    }

    private static List<String> violations(EndpointSecurityRules.Endpoint endpoint) {
        return EndpointSecurityRules.violations(List.of(endpoint), PUBLIC, Permissions::isKnown);
    }

    @Test
    void anEndpointWithAKnownPermissionOrDeclaredPublicPasses() {
        assertThat(violations(endpoint(HttpMethod.GET, "/api/v1/admin/settings", "hasAuthority('settings:read')")))
                .isEmpty();
        assertThat(violations(endpoint(
                        HttpMethod.PUT,
                        "/api/v1/admin/settings/{key}",
                        "hasAnyAuthority('settings:manage', 'audit:read')")))
                .isEmpty();
        assertThat(violations(endpoint(HttpMethod.POST, "/api/v1/auth/login", null)))
                .isEmpty();
    }

    @Test
    void anEndpointWithNeitherIsRefused() {
        assertThat(violations(endpoint(HttpMethod.GET, "/api/v1/admin/forgotten", null)))
                .singleElement()
                .asString()
                .contains("has no @PreAuthorize");
        // Public for POST only: a GET on the same path is not covered.
        assertThat(violations(endpoint(HttpMethod.GET, "/api/v1/auth/login", null)))
                .hasSize(1);
        // No method restriction: every method must be public.
        assertThat(violations(endpoint(null, "/api/v1/auth/login", null))).hasSize(1);
    }

    @Test
    void rolesPermitAllUnknownCodesAndNonLiteralsAreRefused() {
        assertThat(violations(endpoint(HttpMethod.GET, "/a", "hasRole('ADMIN')")))
                .singleElement()
                .asString()
                .contains("hasRole");
        assertThat(violations(endpoint(HttpMethod.GET, "/a", "permitAll()")))
                .singleElement()
                .asString()
                .contains("permitAll");
        assertThat(violations(endpoint(HttpMethod.GET, "/a", "hasAuthority('setings:read')")))
                .singleElement()
                .asString()
                .contains("unknown permission 'setings:read'");
        assertThat(violations(endpoint(HttpMethod.GET, "/a", "hasAuthority(T(Some).CODE)")))
                .singleElement()
                .asString()
                .contains("quoted literals");
    }

    @Test
    void permissionCodesAreWellFormedAndKnown() {
        assertThat(Permissions.all())
                .isNotEmpty()
                .allMatch(code -> Permissions.FORMAT.matcher(code).matches());
        assertThat(Permissions.isKnown(Permissions.SETTINGS_MANAGE)).isTrue();
        assertThat(Permissions.isKnown("settings:delete")).isFalse();
    }

    @Test
    void staffActOnlyStrictlyBelowTheirOwnLevelAndNeverOnThemselves() {
        UUID me = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        int support = 3;
        int platformAdmin = 1;

        assertThatCode(() -> StaffHierarchy.requireCanActOn(me, platformAdmin, other, support))
                .doesNotThrowAnyException();
        assertThatCode(() -> StaffHierarchy.requireCanActOn(me, support, other, StaffHierarchy.NOT_STAFF))
                .doesNotThrowAnyException();

        assertForbidden(
                () -> StaffHierarchy.requireCanActOn(me, support, other, support),
                CommonErrorCode.TARGET_NOT_BELOW_YOUR_LEVEL);
        assertForbidden(
                () -> StaffHierarchy.requireCanActOn(me, support, other, platformAdmin),
                CommonErrorCode.TARGET_NOT_BELOW_YOUR_LEVEL);
        assertForbidden(
                () -> StaffHierarchy.requireCanActOn(me, StaffHierarchy.SUPER_ADMIN_LEVEL, me, support),
                CommonErrorCode.CANNOT_ACT_ON_OWN_ACCOUNT);
    }

    @Test
    void aSuperAdminMayManageAnotherSuperAdminButOnlyForStaffManagement() {
        UUID me = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        int superAdmin = StaffHierarchy.SUPER_ADMIN_LEVEL;

        assertThatCode(() -> StaffHierarchy.requireCanManageStaff(me, superAdmin, other, superAdmin))
                .doesNotThrowAnyException();
        assertForbidden(
                () -> StaffHierarchy.requireCanActOn(me, superAdmin, other, superAdmin),
                CommonErrorCode.TARGET_NOT_BELOW_YOUR_LEVEL);
        assertForbidden(
                () -> StaffHierarchy.requireCanManageStaff(me, 1, other, 1),
                CommonErrorCode.TARGET_NOT_BELOW_YOUR_LEVEL);
        assertForbidden(
                () -> StaffHierarchy.requireCanManageStaff(me, superAdmin, me, superAdmin),
                CommonErrorCode.CANNOT_ACT_ON_OWN_ACCOUNT);
    }

    @Test
    void tokensIssuedBeforeTheCutOffAreRefused() {
        Instant cutOff = Instant.parse("2026-06-01T08:00:00.700Z");
        AuthenticatedUser user = new AuthenticatedUser(
                UUID.randomUUID(), true, Set.of(), Set.of(), StaffHierarchy.NOT_STAFF, false, cutOff);

        assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-06-01T07:59:59Z")))
                .isFalse();
        // Same second as the cut-off: the token issued right after a password change must work.
        assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-06-01T08:00:00Z")))
                .isTrue();
        assertThat(user.acceptsTokenIssuedAt(null)).isFalse();
        assertThat(user.isStaff()).isFalse();
    }

    private static void assertForbidden(Runnable action, CommonErrorCode code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(
                        ApiException.Forbidden.class,
                        ex -> assertThat(ex.errorCode()).isEqualTo(code));
    }
}
