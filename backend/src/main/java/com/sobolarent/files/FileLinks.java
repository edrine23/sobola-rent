package com.sobolarent.files;

import java.time.Instant;

/**
 * Where to fetch a file. Usable directly in an {@code <img src>} (after the API origin).
 *
 * @param thumbnailUrl null when there is none (PDFs)
 * @param expiresAt when private links stop working (ask again for new ones); null for public links
 */
public record FileLinks(String url, String thumbnailUrl, Instant expiresAt) {}
