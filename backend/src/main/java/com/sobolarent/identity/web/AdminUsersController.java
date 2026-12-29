package com.sobolarent.identity.web;

import com.sobolarent.identity.application.EndUserSessions;
import com.sobolarent.identity.application.LookUpAccount;
import com.sobolarent.identity.application.ReactivateUser;
import com.sobolarent.identity.application.ReleasePhone;
import com.sobolarent.identity.application.SuspendUser;
import com.sobolarent.identity.application.ViewAccount;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff actions on any account (members and staff). The permission is checked here; the use cases
 * add the hierarchy (only accounts below your own level, never your own) and audit every action.
 */
@Tag(
        name = "Admin: accounts",
        description = "Find an account and act on it: suspend, reactivate, sign out, release a phone.")
@RestController
@RequestMapping("/api/v1/admin/users")
class AdminUsersController {

    private static final String HIERARCHY_403 = "`FORBIDDEN`: missing the permission. `TARGET_NOT_BELOW_YOUR_LEVEL`, "
            + "`CANNOT_ACT_ON_OWN_ACCOUNT`: the staff hierarchy.";
    private static final String REASON_400 = "`VALIDATION_FAILED`: a reason is required.";

    private final ViewAccount viewAccount;
    private final LookUpAccount lookUpAccount;
    private final SuspendUser suspendUser;
    private final ReactivateUser reactivateUser;
    private final EndUserSessions endUserSessions;
    private final ReleasePhone releasePhone;

    AdminUsersController(
            ViewAccount viewAccount,
            LookUpAccount lookUpAccount,
            SuspendUser suspendUser,
            ReactivateUser reactivateUser,
            EndUserSessions endUserSessions,
            ReleasePhone releasePhone) {
        this.viewAccount = viewAccount;
        this.lookUpAccount = lookUpAccount;
        this.suspendUser = suspendUser;
        this.reactivateUser = reactivateUser;
        this.endUserSessions = endUserSessions;
        this.releasePhone = releasePhone;
    }

    @Operation(
            summary = "An account",
            description = "Profile, state and roles. Needs `user:read`; the account must be below your level, and "
                    + "every look is audited.")
    @ApiResponse(responseCode = "200", description = "The account.")
    @ApiResponse(responseCode = "403", description = HIERARCHY_403)
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @GetMapping("/{userId}")
    @PreAuthorize("hasAuthority('user:read')")
    AdminAccountResponse view(@PathVariable UUID userId) {
        return AdminAccountResponse.of(viewAccount.handle(userId));
    }

    @Operation(
            summary = "Find an account",
            description = "By exactly one of Sobola ID, email or phone, in any spelling. A POST so that emails and "
                    + "phone numbers never sit in URLs. Needs `user:read`; the hierarchy applies; audited.")
    @ApiResponse(responseCode = "200", description = "The account.")
    @ApiResponse(
            responseCode = "400",
            description = "`REQUEST_INVALID`: none or several given, or not a Ugandan mobile number.")
    @ApiResponse(responseCode = "403", description = HIERARCHY_403)
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @PostMapping("/lookup")
    @PreAuthorize("hasAuthority('user:read')")
    AdminAccountResponse lookUp(@Valid @RequestBody LookupRequest body) {
        return AdminAccountResponse.of(lookUpAccount.handle(body.toCommand()));
    }

    @Operation(
            summary = "Suspend an account",
            description = "For fraud or abuse. Every session ends at once, live access tokens included; sign-in "
                    + "answers `ACCOUNT_SUSPENDED`. Reversible. Needs `user:suspend`.")
    @ApiResponse(responseCode = "204", description = "Suspended.")
    @ApiResponse(responseCode = "400", description = REASON_400)
    @ApiResponse(responseCode = "403", description = HIERARCHY_403)
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @ApiResponse(responseCode = "409", description = "`ACCOUNT_STATUS_CONFLICT`: not active.")
    @PostMapping("/{userId}/suspend")
    @PreAuthorize("hasAuthority('user:suspend')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void suspend(@PathVariable UUID userId, @Valid @RequestBody StaffActionRequest body) {
        suspendUser.handle(userId, body.reason());
    }

    @Operation(
            summary = "Reactivate an account",
            description = "Lifts a suspension; the person signs in again. Needs `user:reactivate`.")
    @ApiResponse(responseCode = "204", description = "Active again.")
    @ApiResponse(responseCode = "400", description = REASON_400)
    @ApiResponse(responseCode = "403", description = HIERARCHY_403)
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @ApiResponse(responseCode = "409", description = "`ACCOUNT_STATUS_CONFLICT`: not suspended.")
    @PostMapping("/{userId}/reactivate")
    @PreAuthorize("hasAuthority('user:reactivate')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reactivate(@PathVariable UUID userId, @Valid @RequestBody StaffActionRequest body) {
        reactivateUser.handle(userId, body.reason());
    }

    @Operation(
            summary = "Sign an account out everywhere",
            description = "Every session ends, live access tokens included; the account stays active. Needs "
                    + "`user:force-logout`.")
    @ApiResponse(responseCode = "204", description = "Signed out everywhere.")
    @ApiResponse(responseCode = "400", description = REASON_400)
    @ApiResponse(responseCode = "403", description = HIERARCHY_403)
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @DeleteMapping("/{userId}/sessions")
    @PreAuthorize("hasAuthority('user:force-logout')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void endSessions(@PathVariable UUID userId, @Valid @RequestBody StaffActionRequest body) {
        endUserSessions.handle(userId, body.reason());
    }

    @Operation(
            summary = "Release a recycled phone number",
            description = "When the network has given the number to someone else. It leaves the account with its "
                    + "verification, codes sent to it stop working, every session ends, and the owner is emailed. "
                    + "Needs `user:release-phone`.")
    @ApiResponse(responseCode = "204", description = "Released.")
    @ApiResponse(responseCode = "400", description = REASON_400)
    @ApiResponse(responseCode = "403", description = HIERARCHY_403)
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @ApiResponse(responseCode = "409", description = "`NO_PHONE_ON_ACCOUNT`.")
    @PostMapping("/{userId}/release-phone")
    @PreAuthorize("hasAuthority('user:release-phone')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void releasePhone(@PathVariable UUID userId, @Valid @RequestBody StaffActionRequest body) {
        releasePhone.handle(userId, body.reason());
    }
}
