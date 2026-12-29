package com.sobolarent.identity.web;

import com.sobolarent.identity.application.ConfirmContactChange;
import com.sobolarent.identity.application.RequestContactChange;
import com.sobolarent.identity.domain.DeliveryChannel;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Changing my email or phone in two steps: request (password and the new value; a code goes to the
 * new one), then confirm (the code; answers with a fresh session, every other session ends).
 */
@Tag(name = "Contact details", description = "Change my email address or phone number.")
@RestController
@RequestMapping("/api/v1/me")
class MeContactController {

    private static final String CONFIRM_DESCRIPTION = "With the code sent to the new value. The change applies now "
            + "and the new value counts as verified; the old one is told. Every session ends, live access tokens "
            + "included, and this device gets a NEW session in the answer: replace the stored tokens.";
    private static final String CONFIRM_422 =
            "`VERIFICATION_CODE_INVALID`, `VERIFICATION_CODE_EXPIRED` or " + "`CONTACT_UNCHANGED`.";

    private final RequestContactChange requestContactChange;
    private final ConfirmContactChange confirmContactChange;
    private final RefreshTokenTransport transport;

    MeContactController(
            RequestContactChange requestContactChange,
            ConfirmContactChange confirmContactChange,
            RefreshTokenTransport transport) {
        this.requestContactChange = requestContactChange;
        this.confirmContactChange = confirmContactChange;
        this.transport = transport;
    }

    @Operation(
            summary = "Change my email: send a code",
            description = "Needs my current password. A code goes to the NEW address; nothing changes until it is "
                    + "confirmed, so the current address keeps working. Staff keep `@sobolarent.com` addresses; "
                    + "members cannot use them.")
    @ApiResponse(responseCode = "202", description = "A code is on its way to the new address.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`.")
    @ApiResponse(responseCode = "409", description = "`EMAIL_ALREADY_REGISTERED`.")
    @ApiResponse(
            responseCode = "422",
            description = "`CURRENT_PASSWORD_INCORRECT`, `CONTACT_UNCHANGED`, `STAFF_EMAIL_REQUIRED` or "
                    + "`STAFF_EMAIL_NOT_ALLOWED`.")
    @ApiResponse(
            responseCode = "429",
            description = "`VERIFICATION_SEND_LIMIT` or `AUTH_TOO_MANY_ATTEMPTS` (wrong passwords). See `Retry-After`.")
    @PostMapping("/email")
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void requestEmailChange(@Valid @RequestBody ChangeEmailRequest body) {
        requestContactChange.handle(body.toCommand());
    }

    @Operation(summary = "Change my email: confirm", description = CONFIRM_DESCRIPTION)
    @ApiResponse(responseCode = "200", description = "Changed; a new session for this device.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: not 6 digits (costs no try).")
    @ApiResponse(responseCode = "409", description = "`EMAIL_ALREADY_REGISTERED`: taken in the meantime.")
    @ApiResponse(responseCode = "422", description = CONFIRM_422)
    @PostMapping("/email/confirm")
    @PreAuthorize("isAuthenticated()")
    SessionResponse confirmEmailChange(
            @Valid @RequestBody CodeRequest body, HttpServletRequest request, HttpServletResponse response) {
        return transport.respond(confirmContactChange.handle(DeliveryChannel.EMAIL, body.code()), request, response);
    }

    @Operation(
            summary = "Change or add my phone: send a code",
            description = "Needs my current password. An SMS code goes to the NEW number; nothing changes until it "
                    + "is confirmed.")
    @ApiResponse(responseCode = "202", description = "An SMS is on its way to the new number.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: not a Ugandan mobile number.")
    @ApiResponse(responseCode = "409", description = "`PHONE_ALREADY_REGISTERED`.")
    @ApiResponse(responseCode = "422", description = "`CURRENT_PASSWORD_INCORRECT` or `CONTACT_UNCHANGED`.")
    @ApiResponse(
            responseCode = "429",
            description = "`VERIFICATION_SEND_LIMIT` or `AUTH_TOO_MANY_ATTEMPTS` (wrong passwords). See `Retry-After`.")
    @PostMapping("/phone")
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void requestPhoneChange(@Valid @RequestBody ChangePhoneRequest body) {
        requestContactChange.handle(body.toCommand());
    }

    @Operation(summary = "Change or add my phone: confirm", description = CONFIRM_DESCRIPTION)
    @ApiResponse(responseCode = "200", description = "Changed; a new session for this device.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: not 6 digits (costs no try).")
    @ApiResponse(responseCode = "409", description = "`PHONE_ALREADY_REGISTERED`: taken in the meantime.")
    @ApiResponse(responseCode = "422", description = CONFIRM_422)
    @PostMapping("/phone/confirm")
    @PreAuthorize("isAuthenticated()")
    SessionResponse confirmPhoneChange(
            @Valid @RequestBody CodeRequest body, HttpServletRequest request, HttpServletResponse response) {
        return transport.respond(confirmContactChange.handle(DeliveryChannel.SMS, body.code()), request, response);
    }
}
