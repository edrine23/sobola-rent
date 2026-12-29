package com.sobolarent.identity.web;

import com.sobolarent.identity.application.ConfirmVerificationCode;
import com.sobolarent.identity.application.SendVerificationCode;
import com.sobolarent.identity.domain.DeliveryChannel;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Verifying my own email and phone. Any signed-in user. */
@Tag(name = "Verification", description = "Prove that my email address and phone number are mine.")
@RestController
@RequestMapping("/api/v1/me/verification")
class MeVerificationController {

    private static final String SEND_DESCRIPTION = "Sign-up already sent the first code. A new code replaces the "
            + "previous one and is valid 15 minutes. Wait 60 seconds between codes; at most 5 an hour.";

    private final SendVerificationCode sendVerificationCode;
    private final ConfirmVerificationCode confirmVerificationCode;

    MeVerificationController(
            SendVerificationCode sendVerificationCode, ConfirmVerificationCode confirmVerificationCode) {
        this.sendVerificationCode = sendVerificationCode;
        this.confirmVerificationCode = confirmVerificationCode;
    }

    @Operation(summary = "Send a code to my email", description = SEND_DESCRIPTION)
    @ApiResponse(responseCode = "202", description = "A code is on its way.")
    @ApiResponse(responseCode = "204", description = "Already verified; nothing was sent.")
    @ApiResponse(
            responseCode = "429",
            description = "`VERIFICATION_SEND_LIMIT`: a code was sent too recently. See `Retry-After`.")
    @PostMapping("/email")
    @PreAuthorize("isAuthenticated()")
    ResponseEntity<Void> sendEmailCode() {
        return sent(sendVerificationCode.handle(DeliveryChannel.EMAIL));
    }

    @Operation(
            summary = "Verify my email",
            description = "With the code sent to it. 5 wrong codes end it. Safe to repeat once verified.")
    @ApiResponse(responseCode = "204", description = "Verified (or already was).")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: not 6 digits (costs no try).")
    @ApiResponse(
            responseCode = "422",
            description = "`VERIFICATION_CODE_INVALID` (wrong, try again) or `VERIFICATION_CODE_EXPIRED` (ask for a "
                    + "new one).")
    @PostMapping("/email/confirm")
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void confirmEmail(@Valid @RequestBody CodeRequest body) {
        confirmVerificationCode.handle(DeliveryChannel.EMAIL, body.code());
    }

    @Operation(
            summary = "Send a code to my phone",
            description = SEND_DESCRIPTION + " At most 10 SMS codes a day " + "to one number.")
    @ApiResponse(responseCode = "202", description = "An SMS is on its way.")
    @ApiResponse(responseCode = "204", description = "Already verified; nothing was sent.")
    @ApiResponse(responseCode = "409", description = "`NO_PHONE_ON_ACCOUNT`: add a phone number first.")
    @ApiResponse(
            responseCode = "429",
            description = "`VERIFICATION_SEND_LIMIT`: a code was sent too recently. See `Retry-After`.")
    @PostMapping("/phone")
    @PreAuthorize("isAuthenticated()")
    ResponseEntity<Void> sendPhoneCode() {
        return sent(sendVerificationCode.handle(DeliveryChannel.SMS));
    }

    @Operation(
            summary = "Verify my phone",
            description = "With the code sent to it by SMS. 5 wrong codes end it. Safe to repeat once verified.")
    @ApiResponse(responseCode = "204", description = "Verified (or already was).")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: not 6 digits (costs no try).")
    @ApiResponse(
            responseCode = "422",
            description = "`VERIFICATION_CODE_INVALID` (wrong, try again) or `VERIFICATION_CODE_EXPIRED` (ask for a "
                    + "new one).")
    @PostMapping("/phone/confirm")
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void confirmPhone(@Valid @RequestBody CodeRequest body) {
        confirmVerificationCode.handle(DeliveryChannel.SMS, body.code());
    }

    private static ResponseEntity<Void> sent(SendVerificationCode.Outcome outcome) {
        return outcome == SendVerificationCode.Outcome.SENT
                ? ResponseEntity.accepted().build()
                : ResponseEntity.noContent().build();
    }
}
