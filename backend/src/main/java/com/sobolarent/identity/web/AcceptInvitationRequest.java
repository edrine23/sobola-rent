package com.sobolarent.identity.web;

import com.sobolarent.identity.application.AcceptStaffInvitation;
import com.sobolarent.platform.validation.StrongPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The token from the invitation link (after {@code #token=}) and the password the invitee chooses. */
record AcceptInvitationRequest(
        @Schema(example = "q3J9vX2mT5hN8pL1rW6yK4dF7gB0cZaE_sUiOoPjHxM") @NotBlank @Size(max = 100)
        String token,

        @Schema(example = "green-bananas-under-rain") @NotBlank @StrongPassword
        String password) {

    AcceptStaffInvitation.Command toCommand() {
        return new AcceptStaffInvitation.Command(token, password);
    }

    @Override
    public String toString() {
        return "AcceptInvitationRequest[***]";
    }
}
