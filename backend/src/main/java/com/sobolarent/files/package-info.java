/**
 * Uploaded documents and photos: checked (type from the bytes, virus scan), cleaned (images
 * re-encoded without metadata), stored privately (sensitive ones sealed) and shown through
 * short-lived signed links.
 *
 * <p>Other modules attach an upload to their own record through {@link com.sobolarent.files.FilesApi}
 * and decide who else may read their files by implementing {@link com.sobolarent.files.FileAccessPolicy}.
 * This module depends on the platform only, so any module may use it without a cycle.
 *
 * <p>See {@code docs/features/files.md}.
 */
@ApplicationModule(displayName = "Files", allowedDependencies = "platform")
package com.sobolarent.files;

import org.springframework.modulith.ApplicationModule;
