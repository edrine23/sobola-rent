package com.sobolarent.identity.web;

import com.sobolarent.identity.application.RequestPasswordReset;
import com.sobolarent.identity.application.ResetPassword;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A forgotten password. Both endpoints are public (declared in {@link IdentityWebConfig}). */
@Tag(name = "Password recovery", description = "Set a new password with a code, without signing in.")
@RestController
@RequestMapping("/api/v1/auth/password")
class PasswordRecoveryController {

    private final RequestPasswordReset requestPasswordReset;
    private final ResetPassword resetPassword;

    PasswordRecoveryController(RequestPasswordReset requestPasswordReset, ResetPassword resetPassword) {
        this.requestPasswordReset = requestPasswordReset;
        this.resetPassword = resetPassword;
    }

    @Operation(
            summary = "Forgot my password",
            description = "Sends a 6-digit code, valid 15 minutes, to what was typed: an email address gets an email, "
                    + "a phone number an SMS. Always answers 202, whether or not the account exists, so it cannot be "
                    + "used to find out who has an account.")
    @ApiResponse(responseCode = "202", description = "If the account exists and is active, a code is on its way.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`.")
    @ApiResponse(responseCode = "429", description = "`RATE_LIMITED`: 10 an hour per address. See `Retry-After`.")
    @PostMapping("/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void forgot(@Valid @RequestBody ForgotPasswordRequest body) {
        requestPasswordReset.handle(body.identifier());
    }

    @Operation(
            summary = "Reset my password",
            description = "With the code. Every session ends, on every device; then sign in with the new password. A "
                    + "sign-in lockout of the account is lifted, and the other channel (SMS or email) is told.")
    @ApiResponse(responseCode = "204", description = "Changed. Sign in.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: the new password breaks the policy.")
    @ApiResponse(
            responseCode = "422",
            description = "`VERIFICATION_CODE_INVALID`, `VERIFICATION_CODE_EXPIRED` (also for an unknown account), "
                    + "`PASSWORD_REUSED` or `PASSWORD_TOO_PERSONAL`.")
    @ApiResponse(responseCode = "429", description = "`RATE_LIMITED`: 30 an hour per address. See `Retry-After`.")
    @PostMapping("/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@Valid @RequestBody ResetPasswordRequest body) {
        resetPassword.handle(body.toCommand());
    }
}
