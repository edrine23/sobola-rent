package com.sobolarent.platform.security;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Every permission code the application checks, in one list. Format: {@code resource:action}
 * (lower case, hyphens allowed), such as {@code property:create}.
 *
 * <p>Use them as {@code @PreAuthorize("hasAuthority('settings:manage')")}. {@link
 * EndpointSecurityVerifier} stops the app if an annotation names a code that is not declared
 * here, so a typo can never silently lock (or open) an endpoint.
 *
 * <p>Roles are database rows that bundle these codes (identity module, M3). Each milestone adds the
 * codes it needs, grouped by module.
 */
public final class Permissions {

    // ----- platform (the admin screens for these come in a later milestone) -----
    public static final String SETTINGS_READ = "settings:read";
    public static final String SETTINGS_MANAGE = "settings:manage";
    public static final String AUDIT_READ = "audit:read";

    // ----- notifications (M4) -----
    public static final String NOTIFICATION_READ = "notification:read";

    // ----- identity: staff and staff actions on accounts (M5) -----
    public static final String STAFF_CREATE = "staff:create";
    public static final String STAFF_MANAGE_ROLES = "staff:manage-roles";
    public static final String STAFF_DEACTIVATE = "staff:deactivate";
    public static final String USER_READ = "user:read";
    public static final String USER_SUSPEND = "user:suspend";
    public static final String USER_REACTIVATE = "user:reactivate";
    public static final String USER_FORCE_LOGOUT = "user:force-logout";
    public static final String USER_RELEASE_PHONE = "user:release-phone";

    // ----- files (M6) -----
    public static final String FILE_READ_SENSITIVE = "file:read-sensitive";

    // ----- verification: national ID reviews (M7) -----
    public static final String VERIFICATION_REVIEW = "verification:review";
    public static final String VERIFICATION_REVOKE = "verification:revoke";
    public static final String NIN_READ_FULL = "nin:read-full";

    // ----- legal: terms, privacy notice and agreements (M8) -----
    public static final String LEGAL_MANAGE = "legal:manage";

    static final Pattern FORMAT = Pattern.compile("[a-z]+(-[a-z]+)*:[a-z]+(-[a-z]+)*");
    private static final Set<String> ALL = collect();

    private Permissions() {}

    public static Set<String> all() {
        return ALL;
    }

    public static boolean isKnown(String permission) {
        return ALL.contains(permission);
    }

    private static Set<String> collect() {
        Set<String> codes = new LinkedHashSet<>();
        Arrays.stream(Permissions.class.getDeclaredFields())
                .filter(field -> Modifier.isPublic(field.getModifiers())
                        && Modifier.isStatic(field.getModifiers())
                        && field.getType() == String.class)
                .forEach(field -> {
                    String code = read(field);
                    if (!FORMAT.matcher(code).matches()) {
                        throw new IllegalStateException(
                                "Permission " + field.getName() + " must look like 'resource:action': " + code);
                    }
                    if (!codes.add(code)) {
                        throw new IllegalStateException("Duplicate permission code: " + code);
                    }
                });
        return Set.copyOf(codes);
    }

    private static String read(Field field) {
        try {
            return (String) field.get(null);
        } catch (IllegalAccessException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
