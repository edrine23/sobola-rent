package com.sobolarent.legal.web;

import com.sobolarent.legal.application.AcceptLegalDocument;
import com.sobolarent.legal.application.ChangeMarketingConsents;
import com.sobolarent.legal.application.ViewMyLegalStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in member's acceptances and consents. Always reachable, even when terms are pending. */
@Tag(name = "My legal", description = "What I accepted, what is pending, and my marketing choices.")
@RestController
class MyLegalController {

    private final ViewMyLegalStatus viewMine;
    private final AcceptLegalDocument accept;
    private final ChangeMarketingConsents consents;

    MyLegalController(ViewMyLegalStatus viewMine, AcceptLegalDocument accept, ChangeMarketingConsents consents) {
        this.viewMine = viewMine;
        this.accept = accept;
        this.consents = consents;
    }

    @Operation(
            summary = "My legal position",
            description = "Each document with the version I accepted, the version in force, `required` (the API is "
                    + "closed to me until I accept it) and `upcoming`; my consents; every acceptance I gave. Open this "
                    + "on a 403 `TERMS_ACCEPTANCE_REQUIRED`.")
    @ApiResponse(responseCode = "200", description = "My position.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @GetMapping("/api/v1/me/legal")
    @PreAuthorize("isAuthenticated()")
    MyLegalResponse mine() {
        return MyLegalResponse.of(viewMine.handle());
    }

    @Operation(
            summary = "Accept a version",
            description = "After showing the text: a version in force, or an announced one (accepting early is fine). "
                    + "Safe to repeat. Answers my updated position.")
    @ApiResponse(responseCode = "200", description = "Accepted.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: unknown type, or a version below 1.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(
            responseCode = "409",
            description = "`LEGAL_VERSION_OUTDATED`: no such version, or older than the one in force. Reload it.")
    @PostMapping("/api/v1/me/legal/acceptances")
    @PreAuthorize("isAuthenticated()")
    MyLegalResponse accept(@Valid @RequestBody AcceptRequest body) {
        return MyLegalResponse.of(accept.handle(body.type(), body.version()));
    }

    @Operation(summary = "My marketing choices", description = "Both off until I turn them on.")
    @ApiResponse(responseCode = "200", description = "My choices.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @GetMapping("/api/v1/me/consents")
    @PreAuthorize("isAuthenticated()")
    ConsentsResponse consents() {
        return ConsentsResponse.of(consents.mine());
    }

    @Operation(
            summary = "Change my marketing choices",
            description = "Send only what changes. Every change is kept as a record. Service messages (codes, "
                    + "decisions, receipts) are sent whatever these say.")
    @ApiResponse(responseCode = "200", description = "My choices now.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @PutMapping("/api/v1/me/consents")
    @PreAuthorize("isAuthenticated()")
    ConsentsResponse changeConsents(@Valid @RequestBody ConsentsRequest body) {
        return ConsentsResponse.of(consents.handle(body.marketingEmail(), body.marketingSms()));
    }
}
