package com.sobolarent.identity.web;

import com.sobolarent.identity.application.AcceptStaffInvitation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Accepting a staff invitation. Public (declared in {@link IdentityWebConfig}): the token is the proof. */
@Tag(name = "Staff invitation", description = "An invited staff member chooses a password.")
@RestController
class StaffInvitationController {

    private final AcceptStaffInvitation acceptStaffInvitation;

    StaffInvitationController(AcceptStaffInvitation acceptStaffInvitation) {
        this.acceptStaffInvitation = acceptStaffInvitation;
    }

    @Operation(
            summary = "Accept a staff invitation",
            description = "The web page reads the token from the link's `#token=` part and sends it with the chosen "
                    + "password. The account becomes active and its email verified; then sign in normally. The link "
                    + "works once, for 72 hours.")
    @ApiResponse(responseCode = "204", description = "Accepted. Sign in.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: the password breaks the policy.")
    @ApiResponse(
            responseCode = "422",
            description = "`INVITATION_INVALID` (unknown, used, replaced or expired) or `PASSWORD_TOO_PERSONAL`.")
    @ApiResponse(responseCode = "429", description = "`RATE_LIMITED`: 30 an hour per address. See `Retry-After`.")
    @PostMapping("/api/v1/auth/staff-invitation/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void accept(@Valid @RequestBody AcceptInvitationRequest body) {
        acceptStaffInvitation.handle(body.toCommand());
    }
}
