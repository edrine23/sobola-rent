package com.sobolarent.notifications.web;

import com.sobolarent.notifications.application.ListUserMessages;
import com.sobolarent.platform.web.PageRequests;
import com.sobolarent.platform.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Support's view of the messages sent to an account. */
@Tag(name = "Admin: messages", description = "Which emails and SMS went to an account, and how delivery went.")
@RestController
@RequestMapping("/api/v1/admin/users/{userId}/messages")
class AdminUserMessagesController {

    private static final Set<String> SORT_FIELDS = Set.of("createdAt");

    private final ListUserMessages listUserMessages;

    AdminUserMessagesController(ListUserMessages listUserMessages) {
        this.listUserMessages = listUserMessages;
    }

    @Operation(
            summary = "Messages sent to an account",
            description = "Newest first by default. Type, channel, masked recipient, status, attempts, times and the "
                    + "last error: never the content. Kept 90 days after each message finished. Needs "
                    + "`notification:read`; the account must be below your own staff level, and every look is "
                    + "audited.")
    @ApiResponse(responseCode = "200", description = "One page of messages.")
    @ApiResponse(responseCode = "400", description = "`REQUEST_INVALID`: bad page, size or sort.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`: no valid access token.")
    @ApiResponse(
            responseCode = "403",
            description = "`FORBIDDEN`: no `notification:read`. `TARGET_NOT_BELOW_YOUR_LEVEL` or "
                    + "`CANNOT_ACT_ON_OWN_ACCOUNT`: the staff hierarchy.")
    @ApiResponse(responseCode = "404", description = "`USER_NOT_FOUND`: no account has this id.")
    @GetMapping
    @PreAuthorize("hasAuthority('notification:read')")
    PageResponse<UserMessageResponse> list(
            @PathVariable UUID userId,
            @Parameter(description = "Page number, from 0", example = "0") @RequestParam(required = false) Integer page,
            @Parameter(description = "Page size, at most 100", example = "20") @RequestParam(required = false)
                    Integer size,
            @Parameter(
                            description = "`createdAt` or `createdAt,asc|desc` (default newest first)",
                            example = "createdAt,desc")
                    @RequestParam(required = false)
                    String sort) {
        return PageResponse.from(
                listUserMessages.handle(userId, PageRequests.of(page, size, sort, SORT_FIELDS, "createdAt")),
                UserMessageResponse::of);
    }
}
