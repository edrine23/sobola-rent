package com.sobolarent.files.web;

import com.sobolarent.files.FilePurpose;
import com.sobolarent.files.application.DeleteFile;
import com.sobolarent.files.application.FileContent;
import com.sobolarent.files.application.ReadFileContent;
import com.sobolarent.files.application.UploadFile;
import com.sobolarent.files.application.ViewFile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Upload is one multipart request: a {@code file} part and a {@code purpose} field. The answer
 * carries links that work directly in an {@code <img src>}.
 */
@Tag(name = "Files", description = "Upload documents and photos, read their details, fetch their bytes.")
@RestController
@RequestMapping("/api/v1/files")
class FilesController {

    private final UploadFile uploadFile;
    private final ViewFile viewFile;
    private final ReadFileContent readFileContent;
    private final DeleteFile deleteFile;

    FilesController(UploadFile uploadFile, ViewFile viewFile, ReadFileContent readFileContent, DeleteFile deleteFile) {
        this.uploadFile = uploadFile;
        this.viewFile = viewFile;
        this.readFileContent = readFileContent;
        this.deleteFile = deleteFile;
    }

    @Operation(
            summary = "Upload a file",
            description = "`multipart/form-data` with a `file` part and a `purpose` field. The answer is final: the "
                    + "file was already scanned, its type judged from its bytes (never its name), and images "
                    + "re-encoded upright without any metadata (GPS included). Photos (JPEG, PNG, WebP) up to "
                    + "10 MB; documents (PDF, JPEG, PNG) up to 15 MB. Identity and landlord documents are sealed. "
                    + "Use the returned id in the next form within 24 hours, or the upload is deleted. Limits: 30 "
                    + "uploads an hour and 200 MB per person, 60 uploads an hour per address.")
    @ApiResponse(
            responseCode = "201",
            description = "Stored. `status` READY, or PENDING_SCAN when the scanner was busy.")
    @ApiResponse(
            responseCode = "400",
            description = "`FILE_EMPTY`; `REQUEST_INVALID`: no `file` part or an unknown `purpose`.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(
            responseCode = "413",
            description = "`FILE_TOO_LARGE` for this purpose; `PAYLOAD_TOO_LARGE` over 16 MB.")
    @ApiResponse(responseCode = "415", description = "`FILE_TYPE_NOT_ALLOWED`: not a type this purpose accepts.")
    @ApiResponse(
            responseCode = "422",
            description = "`FILE_INFECTED` (nothing stored), `IMAGE_UNREADABLE` or `STORAGE_QUOTA_EXCEEDED`.")
    @ApiResponse(
            responseCode = "429",
            description = "`UPLOAD_LIMIT` (per person) or `RATE_LIMITED` (per address). See `Retry-After`.")
    @ApiResponse(responseCode = "503", description = "`STORAGE_UNAVAILABLE`: try again in a moment.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")
    ResponseEntity<FileResponse> upload(
            @Parameter(description = "The file") @RequestPart("file") MultipartFile file,
            @Parameter(description = "What it is for", example = "PROFILE_PHOTO") @RequestParam("purpose")
                    FilePurpose purpose) {
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        FileResponse created = FileResponse.of(uploadFile.handle(bytes, file.getOriginalFilename(), purpose));
        return ResponseEntity.created(URI.create("/api/v1/files/" + created.id()))
                .body(created);
    }

    @Operation(
            summary = "A file's details and fresh links",
            description = "For the uploader, anyone if the file is public, whoever the owning feature allows, and "
                    + "staff with the purpose's permission (identity and landlord documents need "
                    + "`file:read-sensitive`, and every such view is audited). Private links last 5 minutes: call "
                    + "this again when one answers `FILE_LINK_EXPIRED`.")
    @ApiResponse(responseCode = "200", description = "The file, with links once READY.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "404", description = "`FILE_NOT_FOUND`: no such file, or not one you may see.")
    @GetMapping("/{fileId}")
    @PreAuthorize("isAuthenticated()")
    FileResponse view(@PathVariable UUID fileId) {
        return FileResponse.of(viewFile.handle(fileId));
    }

    @Operation(
            summary = "Delete an unused upload",
            description = "Only the uploader, and only while no record uses it (a profile photo is removed with "
                    + "`DELETE /me/photo`).")
    @ApiResponse(responseCode = "204", description = "Deleted.")
    @ApiResponse(responseCode = "401", description = "`UNAUTHENTICATED`.")
    @ApiResponse(responseCode = "404", description = "`FILE_NOT_FOUND`: no such file of yours.")
    @ApiResponse(responseCode = "409", description = "`FILE_IN_USE`.")
    @DeleteMapping("/{fileId}")
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID fileId) {
        deleteFile.handle(fileId);
    }

    @Operation(
            summary = "A file's bytes",
            description = "No token: use the `url` or `thumbnailUrl` from the file's details as they are; the "
                    + "signature in them is the permission (or the file being public). Sent with `nosniff` and a "
                    + "sandboxing Content-Security-Policy, so a browser never runs anything in a file.")
    @ApiResponse(
            responseCode = "200",
            description = "The bytes.",
            content = {
                @Content(mediaType = "image/jpeg", schema = @Schema(type = "string", format = "binary")),
                @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary"))
            })
    @ApiResponse(responseCode = "403", description = "`FILE_LINK_EXPIRED`: fetch the file's details again.")
    @ApiResponse(
            responseCode = "404",
            description = "`FILE_NOT_FOUND`: no such file, a forged or altered link, or a private file without one.")
    @ApiResponse(responseCode = "503", description = "`STORAGE_UNAVAILABLE`.")
    @GetMapping("/{fileId}/content")
    ResponseEntity<byte[]> content(
            @PathVariable UUID fileId,
            @Parameter(description = "`main` or `thumb`", example = "main")
                    @RequestParam(name = "v", defaultValue = "main")
                    String variant,
            @Parameter(description = "Expiry, from the link", example = "1767000300")
                    @RequestParam(name = "exp", required = false)
                    Long expiresAt,
            @Parameter(description = "Signature, from the link") @RequestParam(name = "sig", required = false)
                    String signature) {
        FileContent content = readFileContent.handle(fileId, variant, expiresAt, signature);
        CacheControl cache = content.publicFile()
                ? CacheControl.maxAge(Duration.ofDays(1)).cachePublic()
                : CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate();
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(content.fileName() == null ? fileId.toString() : content.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .contentLength(content.bytes().length)
                .cacheControl(cache)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(
                        "Content-Security-Policy",
                        "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; sandbox")
                .header("X-Content-Type-Options", "nosniff")
                .header("Cross-Origin-Resource-Policy", "cross-origin")
                .body(content.bytes());
    }
}
