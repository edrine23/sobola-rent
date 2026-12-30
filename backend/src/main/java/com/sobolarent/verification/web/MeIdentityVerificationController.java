package com.sobolarent.verification.web;

import com.sobolarent.verification.application.SubmitIdentityVerification;
import com.sobolarent.verification.application.ViewMyIdentityVerification;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in member's own identity verification. */
@Tag(name = "My identity verification", description = "Submit my national ID for review and follow its status.")
@RestController
@RequestMapping("/api/v1/me/identity-verification")
class MeIdentityVerificationController {

    private final ViewMyIdentityVerification viewMine;
    private final SubmitIdentityVerification submit;

    MeIdentityVerificationController(ViewMyIdentityVerification viewMine, SubmitIdentityVerification submit) {
        this.viewMine = viewMine;
        this.submit = submit;
    }

    @Operation(
            summary = "My identity verification",
            description = "My latest submission, or status NOT_STARTED. After a rejection show `rejectionReason` and "
                    + "`note`, and offer \"submit again\" only when `canSubmit` is true.")
    @ApiResponse(responseCode = "200", description = "My latest submission, or NOT_STARTED.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @GetMapping
    @PreAuthorize("isAuthenticated()")
    MyVerificationResponse mine() {
        return MyVerificationResponse.of(viewMine.handle());
    }

    @Operation(
            summary = "Submit my national ID",
            description = "Upload three photos first with `POST /files`, `purpose=KYC_DOCUMENT`: the card's front, "
                    + "its back, and a selfie holding the card. Then send their ids with the NIN, the 9-digit card "
                    + "number, and the names and date of birth exactly as printed. Needs a verified email and phone. "
                    + "One submission at a time, at most 5 in 30 days. Staff review it; the answer comes by email "
                    + "and SMS, and once verified the account's names become the ones on the card.")
    @ApiResponse(responseCode = "201", description = "Submitted: status SUBMITTED.")
    @ApiResponse(
            responseCode = "400",
            description = "`VALIDATION_FAILED`: a missing field, an invalid NIN or card number, a name over 50 "
                    + "characters.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "403", description = "`EMAIL_NOT_VERIFIED`, `PHONE_NOT_VERIFIED`: verify them first.")
    @ApiResponse(
            responseCode = "404",
            description = "`FILE_NOT_FOUND`: an upload that does not exist or is not mine. Nothing is kept.")
    @ApiResponse(
            responseCode = "409",
            description = "`VERIFICATION_ALREADY_OPEN`, `IDENTITY_ALREADY_VERIFIED`; `FILE_NOT_READY` (still being "
                    + "scanned), `FILE_ALREADY_ATTACHED`.")
    @ApiResponse(
            responseCode = "422",
            description = "`UNDERAGE`, `DATE_OF_BIRTH_INVALID`, `VERIFICATION_BLOCKED` (contact support), "
                    + "`VERIFICATION_FILES_NOT_DISTINCT`, `STAFF_ACCOUNT_NOT_ELIGIBLE`, `FILE_WRONG_PURPOSE`.")
    @ApiResponse(
            responseCode = "429",
            description = "`VERIFICATION_SUBMISSION_LIMIT`: more than 5 in 30 days; see `Retry-After`.")
    @PostMapping
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.CREATED)
    MyVerificationResponse submit(@Valid @RequestBody SubmitVerificationRequest body) {
        return MyVerificationResponse.of(submit.handle(body.toCommand()));
    }
}
