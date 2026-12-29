package com.sobolarent.identity.web;

import com.sobolarent.identity.application.ChangeProfilePhoto;
import com.sobolarent.identity.application.RemoveProfilePhoto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's profile photo. Upload it first with {@code POST /api/v1/files}. */
@Tag(name = "Me: photo", description = "Set or remove my profile photo.")
@RestController
@RequestMapping("/api/v1/me/photo")
class MePhotoController {

    private final ChangeProfilePhoto changeProfilePhoto;
    private final RemoveProfilePhoto removeProfilePhoto;

    MePhotoController(ChangeProfilePhoto changeProfilePhoto, RemoveProfilePhoto removeProfilePhoto) {
        this.changeProfilePhoto = changeProfilePhoto;
        this.removeProfilePhoto = removeProfilePhoto;
    }

    @Operation(
            summary = "Set my profile photo",
            description = "Send the id of your own upload with purpose PROFILE_PHOTO. The previous photo is "
                    + "deleted. `GET /me` then shows it under `photo`.")
    @ApiResponse(responseCode = "200", description = "The photo's links.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: no `fileId`.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "404", description = "`FILE_NOT_FOUND`: no such upload of yours.")
    @ApiResponse(
            responseCode = "409",
            description = "`FILE_NOT_READY` (still being scanned) or `FILE_ALREADY_ATTACHED` (already used).")
    @ApiResponse(responseCode = "422", description = "`FILE_WRONG_PURPOSE`: not uploaded as PROFILE_PHOTO.")
    @PutMapping
    @PreAuthorize("isAuthenticated()")
    PhotoResponse change(@Valid @RequestBody ChangePhotoRequest body) {
        return PhotoResponse.of(changeProfilePhoto.handle(body.fileId()));
    }

    @Operation(summary = "Remove my profile photo", description = "The photo is deleted. Removing none is fine.")
    @ApiResponse(responseCode = "204", description = "Removed.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @DeleteMapping
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove() {
        removeProfilePhoto.handle();
    }
}
