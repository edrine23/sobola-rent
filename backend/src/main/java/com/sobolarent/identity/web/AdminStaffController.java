package com.sobolarent.identity.web;

import com.sobolarent.identity.application.ChangeStaffRoles;
import com.sobolarent.identity.application.DeactivateStaff;
import com.sobolarent.identity.application.InviteStaff;
import com.sobolarent.identity.application.ListStaff;
import com.sobolarent.identity.application.ResendStaffInvitation;
import com.sobolarent.platform.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff accounts. Two checks, two layers: the permission here, and the hierarchy in the use case
 * (only roles and accounts below your own level).
 */
@Tag(name = "Admin: staff", description = "Invite staff, change their roles, close their accounts.")
@RestController
@RequestMapping("/api/v1/admin/staff")
class AdminStaffController {

    private static final String HIERARCHY_403 = "`FORBIDDEN`: missing the permission. `TARGET_NOT_BELOW_YOUR_LEVEL`, "
            + "`CANNOT_ACT_ON_OWN_ACCOUNT`: the staff hierarchy.";

    private final InviteStaff inviteStaff;
    private final ListStaff listStaff;
    private final ResendStaffInvitation resendStaffInvitation;
    private final ChangeStaffRoles changeStaffRoles;
    private final DeactivateStaff deactivateStaff;

    AdminStaffController(
            InviteStaff inviteStaff,
            ListStaff listStaff,
            ResendStaffInvitation resendStaffInvitation,
            ChangeStaffRoles changeStaffRoles,
            DeactivateStaff deactivateStaff) {
        this.inviteStaff = inviteStaff;
        this.listStaff = listStaff;
        this.resendStaffInvitation = resendStaffInvitation;
        this.changeStaffRoles = changeStaffRoles;
        this.deactivateStaff = deactivateStaff;
    }

    @Operation(
            summary = "Invite a staff member",
            description = "Creates an INVITED account with an organisation address and emails a link, valid 72 hours, "
                    + "to choose a password; you never know it. Roles must be staff roles below your own level (a "
                    + "super admin may make another super admin, at most 2 in all). The phone is optional and must "
                    + "be free. Needs `staff:create`.")
    @ApiResponse(responseCode = "201", description = "Invited. `Location` points at the account.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`.")
    @ApiResponse(
            responseCode = "403",
            description = "`FORBIDDEN`: no `staff:create`. `ROLE_NOT_BELOW_YOUR_LEVEL`: a role at or above your level.")
    @ApiResponse(
            responseCode = "409",
            description = "`EMAIL_ALREADY_REGISTERED`, `PHONE_ALREADY_REGISTERED` or `SUPER_ADMIN_LIMIT_REACHED`.")
    @ApiResponse(
            responseCode = "422",
            description = "`STAFF_EMAIL_REQUIRED`, `ROLE_UNKNOWN` or `ROLE_NOT_STAFF` (MEMBER or LANDLORD).")
    @PostMapping
    @PreAuthorize("hasAuthority('staff:create')")
    ResponseEntity<AdminAccountResponse> invite(@Valid @RequestBody InviteStaffRequest body) {
        AdminAccountResponse account = AdminAccountResponse.of(inviteStaff.handle(body.toCommand()));
        return ResponseEntity.created(URI.create("/api/v1/admin/users/" + account.id()))
                .body(account);
    }

    @Operation(
            summary = "Staff accounts",
            description = "Every staff account, newest first by default, with roles and state. Needs `user:read`.")
    @ApiResponse(responseCode = "200", description = "One page of staff accounts.")
    @ApiResponse(responseCode = "400", description = "`REQUEST_INVALID`: bad page, size or sort.")
    @ApiResponse(responseCode = "403", description = "`FORBIDDEN`: no `user:read`.")
    @GetMapping
    @PreAuthorize("hasAuthority('user:read')")
    PageResponse<AdminAccountResponse> list(
            @Parameter(description = "Page number, from 0", example = "0") @RequestParam(required = false) Integer page,
            @Parameter(description = "Page size, at most 100", example = "20") @RequestParam(required = false)
                    Integer size,
            @Parameter(
                            description = "`createdAt`, `lastName` or `email`, optionally `,asc|desc`",
                            example = "lastName,asc")
                    @RequestParam(required = false)
                    String sort) {
        return PageResponse.from(listStaff.handle(page, size, sort), AdminAccountResponse::of);
    }

    @Operation(
            summary = "Send a new invitation link",
            description = "For an account that has not accepted yet; the previous link stops working. Needs "
                    + "`staff:create`.")
    @ApiResponse(responseCode = "204", description = "Sent.")
    @ApiResponse(responseCode = "403", description = HIERARCHY_403)
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @ApiResponse(responseCode = "409", description = "`ACCOUNT_STATUS_CONFLICT`: already accepted, or closed.")
    @ApiResponse(responseCode = "422", description = "`NOT_A_STAFF_ACCOUNT`.")
    @PostMapping("/{userId}/invitation")
    @PreAuthorize("hasAuthority('staff:create')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resendInvitation(@PathVariable UUID userId) {
        resendStaffInvitation.handle(userId);
    }

    @Operation(
            summary = "Change a staff member's roles",
            description = "Send the complete new set. Every role added or removed must be below your level; at most "
                    + "2 super admins and never none. Applies on the account's next request. Needs "
                    + "`staff:manage-roles`.")
    @ApiResponse(responseCode = "200", description = "The account with its new roles.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`.")
    @ApiResponse(responseCode = "403", description = HIERARCHY_403 + " `ROLE_NOT_BELOW_YOUR_LEVEL`.")
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @ApiResponse(
            responseCode = "409",
            description = "`SUPER_ADMIN_LIMIT_REACHED`, `LAST_SUPER_ADMIN` or `ACCOUNT_STATUS_CONFLICT` (closed).")
    @ApiResponse(responseCode = "422", description = "`NOT_A_STAFF_ACCOUNT`, `ROLE_UNKNOWN` or `ROLE_NOT_STAFF`.")
    @PutMapping("/{userId}/roles")
    @PreAuthorize("hasAuthority('staff:manage-roles')")
    AdminAccountResponse changeRoles(@PathVariable UUID userId, @Valid @RequestBody ChangeStaffRolesRequest body) {
        return AdminAccountResponse.of(changeStaffRoles.handle(userId, body.roles(), body.reason()));
    }

    @Operation(
            summary = "Close a staff account",
            description = "Permanent: every session ends, an open invitation stops working, the email stays taken. "
                    + "Needs `staff:deactivate`.")
    @ApiResponse(responseCode = "204", description = "Closed.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: a reason is required.")
    @ApiResponse(responseCode = "403", description = HIERARCHY_403)
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`.")
    @ApiResponse(
            responseCode = "409",
            description = "`ACCOUNT_STATUS_CONFLICT` (already closed) or `LAST_SUPER_ADMIN`.")
    @ApiResponse(responseCode = "422", description = "`NOT_A_STAFF_ACCOUNT`.")
    @PostMapping("/{userId}/deactivate")
    @PreAuthorize("hasAuthority('staff:deactivate')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deactivate(@PathVariable UUID userId, @Valid @RequestBody StaffActionRequest body) {
        deactivateStaff.handle(userId, body.reason());
    }
}
